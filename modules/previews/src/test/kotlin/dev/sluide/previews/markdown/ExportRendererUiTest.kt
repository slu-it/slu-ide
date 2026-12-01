package dev.sluide.previews.markdown

import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.time.Duration
import java.util.concurrent.ExecutionException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The offscreen typesetting of the HTML export's math with the bundled KaTeX. Needs a display (`uiTest`). */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class ExportRendererUiTest {
    @Start
    @Suppress("UNUSED_PARAMETER")
    fun start(stage: Stage) {
        // Nothing is shown: the renderer works offscreen.
    }

    @Test
    fun `formulas are typeset by KaTeX`() {
        val rendering =
            WebViewExportRenderer().render(
                listOf(MathSource("x^2", display = false), MathSource("\\frac{a}{b}", display = true)),
            )

        assertEquals(2, rendering.math.size)
        assertTrue(assertNotNull(rendering.math[0]).contains("class=\"katex\""), rendering.math[0])
        assertTrue(assertNotNull(rendering.math[1]).contains("katex-display"), rendering.math[1])
    }

    @Test
    fun `nothing to typeset returns at once`() {
        val started = System.nanoTime()
        val empty = WebViewExportRenderer().render(emptyList())
        assertTrue(empty.math.isEmpty())
        assertTrue(System.nanoTime() - started < Duration.ofSeconds(1).toNanos(), "no engine is started for nothing")
    }

    @Test
    fun `what is not done in time is missing`() {
        val late = WebViewExportRenderer(Duration.ofMillis(1)).render(listOf(MathSource("x", false)))
        assertEquals(listOf(null), late.math)
    }

    @Test
    fun `rendering on the FX thread is refused`() {
        val failure =
            assertFailsWith<ExecutionException> {
                WaitForAsyncUtils
                    .asyncFx<ExportRendering> {
                        WebViewExportRenderer().render(listOf(MathSource("x", false)))
                    }.get()
            }
        assertIs<IllegalStateException>(failure.cause)
    }
}
