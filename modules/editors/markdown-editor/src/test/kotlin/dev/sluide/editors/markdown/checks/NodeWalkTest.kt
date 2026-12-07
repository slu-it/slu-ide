package dev.sluide.editors.markdown.checks

import org.commonmark.node.BlockQuote
import org.commonmark.node.Document
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.Text
import kotlin.test.Test
import kotlin.test.assertEquals

/** [walk]: document order, the three steps, and trees that are deeper than the stack. */
class NodeWalkTest {
    private fun node(
        literal: String,
        vararg children: Node,
    ): Node = Text(literal).also { parent -> children.forEach(parent::appendChild) }

    /** `root( a( a1, a2( a21 ) ), b, c( c1 ) )`, [Text] nodes named by their literal. */
    private fun tree(): Node =
        Document().apply {
            appendChild(node("a", node("a1"), node("a2", node("a21"))))
            appendChild(node("b"))
            appendChild(node("c", node("c1")))
        }

    private fun visited(step: (String) -> Step): List<String> {
        val names = mutableListOf<String>()
        tree().walk {
            val name = (it as Text).literal
            names += name
            step(name)
        }
        return names
    }

    @Test
    fun `nodes come in document order, parents before children`() {
        assertEquals(listOf("a", "a1", "a2", "a21", "b", "c", "c1"), visited { Step.INTO })
    }

    @Test
    fun `OVER skips the children of a node but not its siblings, also after the last child`() {
        assertEquals(listOf("a", "b", "c"), visited { Step.OVER })
        assertEquals(listOf("a", "a1", "a2", "b", "c", "c1"), visited { if (it == "a2") Step.OVER else Step.INTO })
        assertEquals(listOf("a", "a1", "a2", "a21", "b", "c"), visited { if (it == "c") Step.OVER else Step.INTO })
    }

    @Test
    fun `STOP ends the walk`() {
        assertEquals(listOf("a", "a1", "a2"), visited { if (it == "a2") Step.STOP else Step.INTO })
    }

    @Test
    fun `an empty document visits nothing and the walk stays inside the root it was started on`() {
        var count = 0
        Document().walk {
            count++
            Step.INTO
        }
        assertEquals(0, count)
        val inner = tree().firstChild
        val names = mutableListOf<String>()
        inner!!.walk {
            names += (it as Text).literal
            Step.INTO
        }
        assertEquals(listOf("a1", "a2", "a21"), names, "no sibling of the start node is visited")
    }

    @Test
    fun `a tree a hundred thousand levels deep is walked without recursion`() {
        val document = Document()
        var parent: Node = document
        repeat(100_000) {
            BlockQuote().also {
                parent.appendChild(it)
                parent = it
            }
        }
        parent.appendChild(Paragraph())
        var count = 0
        document.walk {
            count++
            Step.INTO
        }
        assertEquals(100_001, count)
    }
}
