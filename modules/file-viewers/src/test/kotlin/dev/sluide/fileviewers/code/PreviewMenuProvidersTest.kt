package dev.sluide.fileviewers.code

import dev.sluide.fileviewers.EditorMenuTarget
import javafx.scene.control.MenuItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PreviewMenuProvidersTest {
    private val target = EditorMenuTarget(3, 0, "")

    private fun provider(vararg texts: String): (EditorMenuTarget) -> List<MenuItem> = { texts.map { MenuItem(it) } }

    private fun PreviewMenuProviders.texts(at: EditorMenuTarget = target) = itemsFor(at).map { it.text }

    @Test
    fun `no provider gives no items`() {
        assertEquals(emptyList<String>(), PreviewMenuProviders().texts())
    }

    @Test
    fun `the items of all providers come in the order the providers were added`() {
        val providers = PreviewMenuProviders()
        providers.add(provider("a", "b"))
        providers.add(provider("c"))
        assertEquals(listOf("a", "b", "c"), providers.texts())
    }

    @Test
    fun `a provider is asked with the target`() {
        val providers = PreviewMenuProviders()
        providers.add { t -> listOf(MenuItem("${t.line}:${t.column}:${t.selectedText}")) }
        assertEquals(listOf("7:0:"), providers.texts(EditorMenuTarget(7, 0, "")))
    }

    @Test
    fun `closing the handle removes only that provider`() {
        val providers = PreviewMenuProviders()
        val first = providers.add(provider("a"))
        providers.add(provider("b"))
        first.close()
        first.close()
        assertEquals(listOf("b"), providers.texts())
    }

    @Test
    fun `the same provider added twice is removed one handle at a time`() {
        val providers = PreviewMenuProviders()
        val same = provider("a")
        val first = providers.add(same)
        providers.add(same)
        first.close()
        assertEquals(listOf("a"), providers.texts())
    }
}
