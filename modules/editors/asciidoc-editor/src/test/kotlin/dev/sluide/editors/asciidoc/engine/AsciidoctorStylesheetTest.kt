package dev.sluide.editors.asciidoc.engine

import kotlin.test.Test
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AsciidoctorStylesheetTest {
    @Test
    fun `the default stylesheet comes from the bundled gem, read once`() {
        val css = asciidoctorStylesheet()

        assertTrue(css.startsWith("/*! Asciidoctor default stylesheet"), css.take(200))
        assertTrue(".admonitionblock" in css && css.length > 20_000, "${css.length} characters")
        assertSame(css, asciidoctorStylesheet())
    }
}
