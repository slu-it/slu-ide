package dev.sluide.previews.markdown

import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The offscreen typesetting of the HTML export's math with the bundled KaTeX. Needs a display (`uiTest`). */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MathTypesetterUiTest {
    @Start
    @Suppress("UNUSED_PARAMETER")
    fun start(stage: Stage) {
        // Nothing is shown: the typesetter works offscreen.
    }

    @Test
    fun `formulas are typeset by KaTeX`() {
        val typeset =
            WebViewMathTypesetter().typeset(
                listOf(MathSource("x^2", display = false), MathSource("\\frac{a}{b}", display = true)),
            )

        assertEquals(2, typeset.size)
        assertTrue(assertNotNull(typeset[0]).contains("class=\"katex\""), typeset[0])
        assertTrue(assertNotNull(typeset[1]).contains("katex-display"), typeset[1])
    }

    @Test
    fun `what is not done in time is missing`() {
        val late = WebViewMathTypesetter(Duration.ofMillis(1)).typeset(listOf(MathSource("x", false)))
        assertEquals(listOf(null), late)
    }
}
