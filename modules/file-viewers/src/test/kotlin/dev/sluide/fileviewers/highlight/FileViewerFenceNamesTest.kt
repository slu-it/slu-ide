package dev.sluide.fileviewers.highlight

import dev.sluide.fileviewers.TestHighlighters
import kotlin.test.Test
import kotlin.test.assertSame

/** The registry's fence names, for the languages of file-viewers; those of editor-core: its FenceNamesTest. */
class FileViewerFenceNamesTest {
    @Test
    fun `fence names map to their highlighters`() {
        val expected =
            mapOf(
                MarkupLanguages.mermaid to listOf("mermaid", "mmd"),
                MarkupLanguages.plantuml to listOf("plantuml", "puml"),
                KqlHighlighter to listOf("kql", "kusto", "csl"),
                GraphQlHighlighter to listOf("graphql", "gql"),
                TomlHighlighter to listOf("toml"),
                BicepHighlighter to listOf("bicep"),
                HclHighlighter to listOf("hcl", "terraform", "tf", "tfvars"),
            )
        for ((highlighter, names) in expected) {
            for (name in names) {
                assertSame(highlighter, TestHighlighters.of(name), "fence name $name")
            }
        }
    }
}
