package dev.sluide.fileviewers.highlight

import dev.sluide.fileviewers.LanguageHighlighter
import dev.sluide.fileviewers.LanguageHighlighters
import org.springframework.stereotype.Component

/** GraphQL, by its fence language and aliases. */
@Component
internal class GraphQlHighlighters : LanguageHighlighters {
    override fun languages(): List<LanguageHighlighter> =
        listOf(LanguageHighlighter(setOf("graphql", "gql"), GraphQlHighlighter))
}
