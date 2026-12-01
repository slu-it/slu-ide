package dev.sluide.editors.intelligence.keypath

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The Go to view made on first use: asking it before the first show makes nothing, and after it forwards. */
class LazyGoToViewTest {
    private class Recording : GoToView {
        override var isShowing = false
        var hasPlace = true
        val calls = mutableListOf<String>()

        override fun show(
            title: String,
            submit: (String) -> Unit,
            chordHeld: Boolean,
        ): Boolean {
            calls += "show $title held=$chordHeld"
            if (!hasPlace) return false
            isShowing = true
            return true
        }

        override fun showProblem(text: String?) {
            calls += "problem $text"
        }

        override fun hide() {
            calls += "hide"
            isShowing = false
        }
    }

    private val made = mutableListOf<Recording>()
    private val view = LazyGoToView(lazy { Recording().also { made += it } })

    @Test
    fun `before the first show nothing is made and the view is hidden`() {
        view.hide()
        view.showProblem("x")

        assertFalse(view.isShowing)
        assertEquals(emptyList(), made)
    }

    @Test
    fun `a show the view cannot make is not shown`() {
        val noPlace = LazyGoToView(lazy { Recording().apply { hasPlace = false } })

        assertFalse(noPlace.show("Go", {}, false))
        assertFalse(noPlace.isShowing)
    }

    @Test
    fun `after the first show the calls reach the view made`() {
        assertTrue(view.show("Go", {}, true))
        assertTrue(view.isShowing)
        view.showProblem("x")
        view.hide()

        assertFalse(view.isShowing)
        assertEquals(listOf("show Go held=true", "problem x", "hide"), made.single().calls)
    }
}
