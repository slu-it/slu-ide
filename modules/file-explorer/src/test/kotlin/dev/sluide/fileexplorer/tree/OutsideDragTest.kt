package dev.sluide.fileexplorer.tree

import dev.sluide.fileexplorer.ExplorerDragOutside
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class OutsideDragTest {
    private val calls = mutableListOf<String>()
    private val files = listOf(Path.of("/p/a.txt"), Path.of("/p/b"))

    private val fake =
        object : ExplorerDragOutside {
            override fun over(
                files: List<Path>,
                screenX: Double,
                screenY: Double,
            ): Boolean {
                calls += "over $files $screenX,$screenY"
                return true
            }

            override fun exit() {
                calls += "exit"
            }

            override fun drop(
                files: List<Path>,
                screenX: Double,
                screenY: Double,
            ): Boolean {
                calls += "drop $files $screenX,$screenY"
                return true
            }
        }

    private fun outside(target: ExplorerDragOutside? = fake) = OutsideDrag { target }

    @Test
    fun `over hands the files and the screen point on`() {
        outside().over(files, 10.0, 20.0)
        assertEquals(listOf("over $files 10.0,20.0"), calls)
    }

    @Test
    fun `exit is called once after moves and not again`() {
        val drag = outside()
        drag.over(files, 1.0, 2.0)
        drag.over(files, 3.0, 4.0)
        drag.exit()
        drag.exit()
        assertEquals(listOf("over $files 1.0,2.0", "over $files 3.0,4.0", "exit"), calls)
    }

    @Test
    fun `exit without a move before calls nothing`() {
        outside().exit()
        assertEquals(emptyList(), calls)
    }

    @Test
    fun `moving out again after an exit calls over and a new exit`() {
        val drag = outside()
        drag.over(files, 1.0, 2.0)
        drag.exit()
        drag.over(files, 5.0, 6.0)
        drag.exit()
        assertEquals(listOf("over $files 1.0,2.0", "exit", "over $files 5.0,6.0", "exit"), calls)
    }

    @Test
    fun `a drop hands the files and the point on and needs no exit afterwards`() {
        val drag = outside()
        drag.over(files, 1.0, 2.0)
        drag.drop(files, 7.0, 8.0)
        drag.exit()
        assertEquals(listOf("over $files 1.0,2.0", "drop $files 7.0,8.0"), calls)
    }

    @Test
    fun `without a target nothing is called, also when it appears later`() {
        var target: ExplorerDragOutside? = null
        val drag = OutsideDrag { target }
        drag.over(files, 1.0, 2.0)
        target = fake
        drag.exit()
        assertEquals(emptyList(), calls)
    }

    @Test
    fun `a target removed during the drag is not called on exit or drop`() {
        var target: ExplorerDragOutside? = fake
        val drag = OutsideDrag { target }
        drag.over(files, 1.0, 2.0)
        target = null
        drag.exit()
        drag.drop(files, 3.0, 4.0)
        assertEquals(listOf("over $files 1.0,2.0"), calls)
    }
}
