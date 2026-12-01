package dev.sluide.editors.core.code

import javafx.scene.control.MenuItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PreviewMenuProvidersTest {
    private fun provider(vararg texts: String): (Int) -> List<MenuItem> = { texts.map { MenuItem(it) } }

    private fun PreviewMenuProviders.texts(offset: Int = 3) = itemsFor(offset).map { it.text }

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
    fun `a provider is asked with the offset`() {
        val providers = PreviewMenuProviders()
        providers.add { offset -> listOf(MenuItem("at $offset")) }
        assertEquals(listOf("at 7"), providers.texts(7))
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
