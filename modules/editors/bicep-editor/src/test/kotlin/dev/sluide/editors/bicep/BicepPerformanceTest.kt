package dev.sluide.editors.bicep

import dev.sluide.editors.core.highlight.assertFast
import dev.sluide.editors.core.highlight.lines
import kotlin.test.Test

/** The Bicep tokenizer takes time linear in the size of a file and its lines; the bounds are generous (assertFast). */
class BicepPerformanceTest {
    @Test
    fun `Bicep tokenizer`() {
        val bicep = BicepHighlighter
        assertFast("Bicep lines", bicep, lines(MAIN_BICEP.lineSequence().joinToString("\n"), count = 500))
        assertFast("Bicep objects", bicep, lines("  name: 'kv-\${prefix}' // c", count = 50_000))
        assertFast("Bicep interpolations", bicep, "var a = '" + "\${'".repeat(50_000) + "\n" + "}'".repeat(50_000))
        assertFast("Bicep braces", bicep, "var a = " + "{".repeat(100_000) + "}".repeat(100_000) + "\n")
        assertFast("Bicep escapes", bicep, "var a = '" + "\\'".repeat(100_000) + "\n")
        assertFast("Bicep block comments", bicep, "/* */".repeat(50_000) + "\n" + "/*".repeat(50_000))
        assertFast("Bicep multi-line strings", bicep, "'''x'''".repeat(50_000) + "\n'''" + "'".repeat(100_000))
        assertFast("Bicep decorators", bicep, "@a.b".repeat(50_000) + "\n" + "@".repeat(100_000) + "\n")
        assertFast("Bicep keys", bicep, "{\n" + "a: b, ".repeat(50_000) + "\n" + "\n:".repeat(50_000))
        assertFast("Bicep members", bicep, "x" + ".?a::b".repeat(50_000) + "\n")
    }
}
