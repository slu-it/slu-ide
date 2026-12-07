package dev.sluide.editors.preview

import dev.sluide.editors.core.FileDropTarget
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PreviewFileDropTest {
    private val files = listOf(Path.of("/project/a.png"))
    private val calls = mutableListOf<String>()

    private val source =
        object : FileDropTarget {
            var takes = true

            override fun dragOver(
                files: List<Path>,
                screenX: Double,
                screenY: Double,
            ): Boolean {
                calls += "over $screenX,$screenY"
                return takes
            }

            override fun dragExit() {
                calls += "exit"
            }

            override fun drop(
                files: List<Path>,
                screenX: Double,
                screenY: Double,
            ): Boolean {
                calls += "drop $screenX,$screenY"
                return takes
            }
        }

    /** The source lies left of x = 100. */
    private val target = PreviewFileDrop(source) { x, _ -> x < 100 }

    @Test
    fun `a drag over the source goes to the source's target with its answer`() {
        assertTrue(target.dragOver(files, 10.0, 5.0))
        source.takes = false
        assertFalse(target.dragOver(files, 20.0, 5.0))
        assertEquals(listOf("over 10.0,5.0", "over 20.0,5.0"), calls)
    }

    @Test
    fun `a drag over the preview takes nothing and hides the source's caret`() {
        assertFalse(target.dragOver(files, 150.0, 5.0))
        assertEquals(listOf("exit"), calls)
    }

    @Test
    fun `leaving the view hides the source's caret`() {
        target.dragExit()
        assertEquals(listOf("exit"), calls)
    }

    @Test
    fun `a drop over the source goes to the source's target with its answer`() {
        assertTrue(target.drop(files, 10.0, 5.0))
        source.takes = false
        assertFalse(target.drop(files, 20.0, 5.0))
        assertEquals(listOf("drop 10.0,5.0", "drop 20.0,5.0"), calls)
    }

    @Test
    fun `a drop over the preview is refused and hides the source's caret`() {
        assertFalse(target.drop(files, 150.0, 5.0))
        assertEquals(listOf("exit"), calls)
    }
}
