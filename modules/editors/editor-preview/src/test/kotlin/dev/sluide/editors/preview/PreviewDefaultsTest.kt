package dev.sluide.editors.preview

import javafx.scene.web.WebEngine
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.fail

/** What a preview offers by default. */
class PreviewDefaultsTest {
    private val plain =
        object : Preview {
            override fun load(
                engine: WebEngine,
                file: Path,
                text: String,
                dark: Boolean,
                root: Path,
            ) {}
        }

    @Test
    fun `a preview shows no dropdown unless it says so`() {
        assertEquals(0, plain.choices.size)
    }

    @Test
    fun `a preview updates on save only and builds no pages unless it says so`() {
        assertNull(plain.liveUpdate)
        assertSame(LiveCost.RELOAD, plain.liveCost, "costs as a full load")
        val failure =
            assertFailsWith<IllegalStateException> { plain.build("a", Path.of("a"), false, Path.of("."), null) }
        assertEquals("This preview does not build its pages", failure.message)
        plain.onProblem { fail("never reported") }
    }

    @Test
    fun `a preview's task boxes are not clickable unless it says so`() {
        assertNull(plain.taskBox("- [ ] a", 0))
        assertFalse(plain.togglesTasks)
    }

    @Test
    fun `a preview's figures cannot be maximized unless it says so`() {
        assertFalse(plain.maximizesFigures)
    }

    @Test
    fun `a live preview's cost is its mechanism's`() {
        val morphing =
            object : Preview {
                override fun load(
                    engine: WebEngine,
                    file: Path,
                    text: String,
                    dark: Boolean,
                    root: Path,
                ) {}

                override val liveUpdate get() = LiveUpdate.MORPH
            }

        assertSame(LiveCost.MORPH, morphing.liveCost)
    }
}
