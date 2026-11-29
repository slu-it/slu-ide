package dev.sluide.previews.preview

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class FoldStateTest {
    /** `["a"]` in an attribute is `[&quot;a&quot;]`: the path, its two escaped quotes and a comma, and the brackets. */
    private val perPath = 2 * "&quot;".length + 1

    @Test
    fun `without a limit all folds are kept`() {
        val all = setOf("/0/b", "/0/a")

        assertSame(all, FoldState.capped(all, Int.MAX_VALUE))
    }

    @Test
    fun `with a limit the first folds in order that fit the attribute are kept, to the character`() {
        val all = setOf("bb", "a")

        assertEquals(emptyList(), FoldState.capped(all, 2 + 1 + perPath - 1).toList())
        assertEquals(listOf("a"), FoldState.capped(all, 2 + 1 + perPath).toList())
        assertEquals(listOf("a"), FoldState.capped(all, 2 + 1 + perPath + 2 + perPath - 1).toList())
        assertEquals(listOf("a", "bb"), FoldState.capped(all, 2 + 1 + perPath + 2 + perPath).toList())
    }

    @Test
    fun `the written attribute stays within the limit and escapes what needs it`() {
        val state = StringBuilder().apply { appendFoldState(setOf("/0/<a&b>", "/0/x"), 40) }.toString()
        val attribute = state.substringAfter("data-collapsed=\"").substringBefore("\"></div>")

        assertEquals("[&quot;/0/&lt;a&amp;b&gt;&quot;]", attribute)
        assertEquals(true, attribute.length <= 40)
    }

    @Test
    fun `a cap keeps the folds the page lacks before those it shows`() {
        val all = setOf("a", "b", "c")
        val two = 2 + 1 + perPath + 1 + perPath

        assertEquals(listOf("b", "c"), FoldState.capped(all, two, setOf("a")).toList())
        assertEquals(listOf("a", "c"), FoldState.capped(all, two, setOf("b")).toList())
        assertEquals(listOf("a", "b", "c"), FoldState.capped(all, 100, setOf("b")).sorted())
    }
}
