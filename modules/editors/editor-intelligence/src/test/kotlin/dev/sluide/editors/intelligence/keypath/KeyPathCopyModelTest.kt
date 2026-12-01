package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.intelligence.KeyPathCopy
import dev.sluide.editors.intelligence.KeyPathPlace
import kotlin.test.Test
import kotlin.test.assertEquals

/** The copy menu's items and the copy key's decision as data, before any control is built. */
class KeyPathCopyModelTest {
    private fun place(vararg copies: KeyPathCopy) = KeyPathPlace(null, emptyList(), copies.toList(), null)

    @Test
    fun `a fresh place gives one item per notation showing its text, a disabled one its reason`() {
        val place =
            place(
                KeyPathCopy("jq / yq", ".a.b"),
                KeyPathCopy("Dotted", null, "a key that is not a string"),
                KeyPathCopy("Bare", null),
            )

        assertEquals(
            listOf(
                CopyChoice("jq / yq   .a.b", ".a.b"),
                CopyChoice("Dotted (a key that is not a string)", null),
                CopyChoice("Bare", null),
            ),
            copyChoices(place, fresh = true),
        )
    }

    @Test
    fun `a reason disables an item even when it has a text`() {
        assertEquals(
            listOf(CopyChoice("jq / yq   . (at the root)", null)),
            copyChoices(place(KeyPathCopy("jq / yq", ".", "at the root")), fresh = true),
        )
    }

    @Test
    fun `a stale index gives one disabled item, checking, whatever the place`() {
        assertEquals(
            listOf(CopyChoice("(checking…)", null)),
            copyChoices(place(KeyPathCopy("jq / yq", ".a")), fresh = false),
        )
        assertEquals(listOf(CopyChoice("(checking…)", null)), copyChoices(null, fresh = false))
    }

    @Test
    fun `no place at the caret gives one disabled item saying so`() {
        assertEquals(listOf(CopyChoice("(no value at the caret)", null)), copyChoices(null, fresh = true))
    }

    @Test
    fun `a place without copies gives the no value item`() {
        assertEquals(listOf(CopyChoice("(no value at the caret)", null)), copyChoices(place(), fresh = true))
    }

    @Test
    fun `the copy key copies the first notation`() {
        val place = place(KeyPathCopy("jq / yq", ".a"), KeyPathCopy("Pointer", "/a"))

        assertEquals(DefaultCopy.Text(".a"), defaultCopy(place))
    }

    @Test
    fun `the copy key without a place or a copy says no value, with a disabled first copy its reason capitalised`() {
        assertEquals(DefaultCopy.Refused("No value at the caret"), defaultCopy(null))
        assertEquals(DefaultCopy.Refused("No value at the caret"), defaultCopy(place()))
        assertEquals(
            DefaultCopy.Refused("At the root"),
            defaultCopy(place(KeyPathCopy("jq / yq", null, "at the root"), KeyPathCopy("Pointer", "/a"))),
        )
        assertEquals(DefaultCopy.Refused("No path to copy"), defaultCopy(place(KeyPathCopy("jq / yq", null))))
        assertEquals(
            DefaultCopy.Refused("At the root"),
            defaultCopy(place(KeyPathCopy("jq / yq", ".", "at the root"))),
            "a reason refuses even a copy with a text",
        )
        assertEquals(DefaultCopy.Refused(""), defaultCopy(place(KeyPathCopy("jq / yq", null, ""))), "an empty reason")
    }
}
