package dev.sluide.ide.explorer

import dev.sluide.editors.core.FileDropTarget
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExplorerEditorDropTest {
    private val log = mutableListOf<String>()
    private val files = listOf(Path.of("/p/a.md"))

    private inner class Target(
        val name: String,
        private val takes: Boolean = true,
    ) : FileDropTarget {
        override fun dragOver(
            files: List<Path>,
            screenX: Double,
            screenY: Double,
        ): Boolean {
            log += "$name over ${screenX.toInt()},${screenY.toInt()}"
            return takes
        }

        override fun dragExit() {
            log += "$name exit"
        }

        override fun drop(
            files: List<Path>,
            screenX: Double,
            screenY: Double,
        ): Boolean {
            log += "$name drop ${screenX.toInt()},${screenY.toInt()}"
            return takes
        }
    }

    /** A view covering the screen x range [from] until [until], whatever the y. */
    private class Surface(
        val from: Double,
        val until: Double,
        override val fileDrop: FileDropTarget?,
    ) : DropSurface {
        override fun contains(
            screenX: Double,
            screenY: Double,
        ) = screenX >= from && screenX < until
    }

    private val left = Target("left")
    private val right = Target("right")
    private var surfaces: List<DropSurface> =
        listOf(Surface(0.0, 100.0, left), Surface(100.0, 200.0, right), Surface(200.0, 300.0, null))

    private var coveredFrom = Double.MAX_VALUE

    /** Points with x from [coveredFrom] on lie under another window. */
    private fun routing() = ExplorerEditorDrop({ surfaces }, covered = { x, _ -> x >= coveredFrom })

    @Test
    fun `over asks the target under the point and returns its answer`() {
        surfaces = listOf(Surface(0.0, 100.0, Target("no", takes = false)))
        assertFalse(routing().over(files, 10.0, 5.0))
        surfaces = listOf(Surface(0.0, 100.0, left))
        assertTrue(routing().over(files, 10.0, 5.0))
        assertEquals(listOf("no over 10,5", "left over 10,5"), log)
    }

    @Test
    fun `moving to another view exits the old target before the new one is asked`() {
        val routing = routing()
        routing.over(files, 10.0, 5.0)
        routing.over(files, 20.0, 5.0)
        routing.over(files, 150.0, 5.0)
        assertEquals(listOf("left over 10,5", "left over 20,5", "left exit", "right over 150,5"), log)
    }

    @Test
    fun `a point outside every view or over one without a drop target exits the current one and returns false`() {
        val routing = routing()
        routing.over(files, 10.0, 5.0)
        assertFalse(routing.over(files, 250.0, 5.0))
        assertFalse(routing.over(files, 500.0, 5.0))
        assertEquals(listOf("left over 10,5", "left exit"), log)
    }

    @Test
    fun `exit exits the current target once`() {
        val routing = routing()
        routing.over(files, 10.0, 5.0)
        routing.exit()
        routing.exit()
        assertEquals(listOf("left over 10,5", "left exit"), log)
    }

    @Test
    fun `a drop goes to the target under the point only, then it is forgotten`() {
        val routing = routing()
        routing.over(files, 10.0, 5.0)
        assertTrue(routing.drop(files, 12.0, 6.0))
        routing.exit()
        assertEquals(listOf("left over 10,5", "left drop 12,6"), log)
    }

    @Test
    fun `a drop on another view than the last over exits the old target and drops on the new one`() {
        val routing = routing()
        routing.over(files, 10.0, 5.0)
        assertTrue(routing.drop(files, 150.0, 6.0))
        assertEquals(listOf("left over 10,5", "left exit", "right drop 150,6"), log)
    }

    @Test
    fun `a drop outside every view exits the current target and takes nothing`() {
        val routing = routing()
        routing.over(files, 10.0, 5.0)
        assertFalse(routing.drop(files, 500.0, 6.0))
        assertEquals(listOf("left over 10,5", "left exit"), log)
    }

    @Test
    fun `a view closed and replaced while dragging exits the old target`() {
        val routing = routing()
        routing.over(files, 10.0, 5.0)
        val replacement = Target("new")
        surfaces = listOf(Surface(0.0, 100.0, replacement))
        routing.over(files, 10.0, 5.0)
        assertEquals(listOf("left over 10,5", "left exit", "new over 10,5"), log)
    }

    @Test
    fun `a view without a drop target on top does not hide one below it at the same point`() {
        surfaces = listOf(Surface(0.0, 100.0, null), Surface(0.0, 100.0, left))
        assertTrue(routing().over(files, 10.0, 5.0))
        assertEquals(listOf("left over 10,5"), log)
    }

    @Test
    fun `a point under another window exits the current target and no target takes the drag or the drop`() {
        val routing = routing()
        routing.over(files, 10.0, 5.0)
        coveredFrom = 50.0
        assertFalse(routing.over(files, 60.0, 5.0))
        assertFalse(routing.drop(files, 60.0, 5.0))
        coveredFrom = Double.MAX_VALUE
        assertTrue(routing.over(files, 10.0, 5.0))
        assertEquals(listOf("left over 10,5", "left exit", "left over 10,5"), log)
    }
}
