package dev.sluide.editors.graphql

import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.syntaxHighlighters
import kotlin.test.Test
import kotlin.test.assertSame

/** The [SyntaxHighlighters] built by Spring from this module's `LanguageHighlighters` bean. */
class GraphQlLanguagesTest {
    private val registry = syntaxHighlighters("dev.sluide.editors.graphql")

    @Test
    fun `fence names map to the GraphQL highlighter, aliases sharing the instance`() {
        for (name in listOf("graphql", "gql")) {
            assertSame(GraphQlHighlighter, registry.forLanguage(name), "fence name $name")
        }
    }
}
