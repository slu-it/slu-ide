package dev.sluide.editors.asciidoc.engine

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The fake keeps the real engine's rules that its users rely on. */
class FakeAsciidocConversionsTest {
    @Test
    fun `whenReady starts the engine`() {
        val fake = FakeAsciidocConversions()

        fake.whenReady {}

        assertEquals(1, fake.starts)
    }

    @Test
    fun `awaitReady refuses the FX thread`() {
        val fake = FakeAsciidocConversions(onFxThread = { true }).apply { becomeReady() }

        val error = assertFailsWith<IllegalStateException> { fake.awaitReady { false } }

        assertEquals("AsciiDoc is converted off the FX thread", error.message)
    }

    @Test
    fun `convert refuses the FX thread`() {
        val fake = FakeAsciidocConversions(onFxThread = { true }).apply { becomeReady() }

        val error = assertFailsWith<IllegalStateException> { fake.convert("text", Path.of("a.adoc"), Path.of(".")) }

        assertEquals("AsciiDoc is converted off the FX thread", error.message)
    }
}
