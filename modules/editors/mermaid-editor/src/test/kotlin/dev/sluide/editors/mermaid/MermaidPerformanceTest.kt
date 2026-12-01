package dev.sluide.editors.mermaid

import dev.sluide.editors.core.highlight.assertFast
import dev.sluide.editors.core.highlight.lines
import kotlin.test.Test

/**
 * Mermaid highlights large files and long lines in time linear in their size: no regex that backtracks over a long
 * line or recurses per character. The bounds are generous, so that a slow machine does not fail them. The fastest of up
 * to three runs counts. Lines with many spans (links) come in fewer copies, since a CI runner was slow with 450,000.
 */
class MermaidPerformanceTest {
    @Test
    fun `Mermaid large files with line rules`() {
        val mermaid = MermaidLanguages.mermaid
        assertFast(
            "Mermaid",
            mermaid,
            "flowchart LR\n" + lines("    A[\"Start\"] -->|go| B{x} -.-> C -. y .-> D ==> E <|-- F ||--o{ G", 10_000),
        )
        assertFast("Mermaid sequence", mermaid, lines("    Alice-xBob: hi ->> there -) x", 25_000))
        assertFast("Mermaid statements", mermaid, lines("    subgraph one %% x"))
    }

    @Test
    fun `Mermaid long lines`() {
        val mermaid = MermaidLanguages.mermaid
        val blanks = " ".repeat(80_000)
        assertFast("Mermaid statement blanks", mermaid, "graph TD\nend${blanks}x\nstate$blanks-\n")
        assertFast("Mermaid dashes", mermaid, "a " + "-".repeat(80_000) + "\nb ." + "-".repeat(80_000) + "x\n")
        assertFast("Mermaid crosses", mermaid, ("a-x" + "b".repeat(100) + " ").repeat(1_000) + "\n")
        assertFast("Mermaid dots", mermaid, "-." + ".".repeat(80_000) + "\n" + "-.-".repeat(30_000) + "\n")
        assertFast("Mermaid quotes and pipes", mermaid, "\"|".repeat(100_000) + "\n" + "|\"".repeat(100_000) + "x\n")
        assertFast("Mermaid first line", mermaid, "%% c\n".repeat(50_000) + "flowchart$blanks LR\n")
    }
}
