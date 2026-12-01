package dev.sluide.editors.plantuml.highlight

import dev.sluide.editors.core.highlight.assertFast
import dev.sluide.editors.core.highlight.lines
import kotlin.test.Test

/** Large files and long lines highlight in time linear in their size (`assertFast`). */
class PlantUmlPerformanceTest {
    @Test
    fun `PlantUML`() {
        val plantuml = PlantUmlLanguage.highlighter
        assertFast("PlantUML", plantuml, "@startuml\n" + lines("A -[#red]-> B : \"x\" /' c '/", 25_000))
        assertFast("PlantUML block comments", plantuml, lines("/' c '/ A -> B -> C -> D : \"x\""))
        assertFast("PlantUML statements", plantuml, lines("    participant A ' x"))
        assertFast("PlantUML dashes", plantuml, "a " + "-".repeat(80_000) + "\nb ." + ".".repeat(80_000) + "\n")
        assertFast("PlantUML brackets", plantuml, "-[".repeat(40_000) + "\n" + "-[#".repeat(40_000) + "\n")
        assertFast("PlantUML quotes and slashes", plantuml, "\"/'".repeat(50_000) + "\n" + "/'".repeat(50_000) + "\n")
    }
}
