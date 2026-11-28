package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import java.time.Duration

/** Input made to hurt: deep nesting, big files, a result that would not fit. */
internal class YamlReformatHostileTest {
    private val indent = FormatIndent(false, 2)

    private fun <T> timed(
        seconds: Long,
        block: () -> T,
    ): T = assertTimeoutPreemptively(Duration.ofSeconds(seconds), ThrowingSupplier { block() })

    @Test
    fun `refuses 201 nested block mappings without a stack overflow`() {
        val text = (0..200).joinToString("\n") { " ".repeat(it) + "k:" } + " 1\n"
        assertEquals(
            FormatOutcome.Refused("The text is nested deeper than 200 levels."),
            timed(10) { YamlFormat.reformat(text, indent, null, 0) },
        )
    }

    @Test
    fun `refuses 100000 nested flow sequences quickly`() {
        val text = "[".repeat(100_000) + "]".repeat(100_000)
        assertEquals(
            FormatOutcome.Refused("The text is nested deeper than 200 levels."),
            timed(10) { YamlFormat.reformat(text, indent, null, 0) },
        )
    }

    @Test
    fun `reformats an 8 MiB multi-document Kubernetes-like text in time`() {
        val document =
            "---\napiVersion: v1\nkind: ConfigMap\nmetadata:\n    name: cm\n    labels:\n" +
                "        app: x   # a comment\ndata:\n    key: |\n        some text\n          indented\n" +
                "    list:\n    - a\n    - {b: 1,c:   2}\n"
        val text = document.repeat(8 * 1024 * 1024 / document.length)
        val outcome = timed(10) { YamlFormat.reformat(text, indent, null, 0) } as FormatOutcome.Changed
        // booleans, so that a failure does not print megabytes
        assertTrue(outcome.text.startsWith("---\napiVersion: v1\nkind: ConfigMap\nmetadata:\n  name: cm\n  labels:\n"))
        assertTrue(outcome.text.contains("    list:\n    - a\n    - {b: 1, c: 2}\n").not())
        assertTrue(outcome.text.contains("  list:\n  - a\n  - {b: 1, c: 2}\n"))
    }

    @Test
    fun `refuses a result past the limit through the seam`() {
        val text = "a:\n    b: 1\n"
        assertEquals(
            FormatOutcome.Refused("The result would be larger than 64 MiB."),
            YamlFormatEngine(maxLength = 9).reformat(text, indent, null, 0) { false },
        )
    }
}
