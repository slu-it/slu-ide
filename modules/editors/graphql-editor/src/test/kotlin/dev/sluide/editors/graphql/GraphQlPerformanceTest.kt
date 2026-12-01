package dev.sluide.editors.graphql

import dev.sluide.editors.core.highlight.assertFast
import dev.sluide.editors.core.highlight.lines
import kotlin.test.Test

/**
 * GraphQL highlights large files and long lines in time linear in their size: no regex that backtracks over a long
 * line or recurses per character. The bounds are generous, so that a slow machine does not fail them; a quadratic
 * version takes from 5 to over 30 seconds. The fastest of up to three runs counts (a busy CI runner once took 3.1 s
 * for a highlighter that takes 0.6 s alone).
 */
class GraphQlPerformanceTest {
    @Test
    fun `GraphQL`() {
        val graphQl = GraphQlHighlighter
        val schema =
            "\"\"\"A user.\"\"\"\ntype User implements Node & Entity @key(fields: \"id\") {\n" +
                "  id: ID!\n  posts(first: Int = 10, tags: [String!]! = [\"a\"]): [[Post!]!]! @deprecated\n}\n" +
                "query Q(\$id: ID!) { me: user(id: \$id) { ...F ... on User @include(if: true) { name } } }\n"
        assertFast("GraphQL schema", graphQl, lines(schema, 10_000))
        for (hostile in listOf("{", "\"", "\"\"\"", "@", "(", "[", "...", "\$", "!", "type ", "extend ", "... on ")) {
            assertFast("GraphQL long line of $hostile", graphQl, hostile.repeat(80_000) + "\n")
        }
        assertFast("GraphQL unterminated block string", graphQl, "type A {\n\"\"\"" + "x\n".repeat(50_000))
        assertFast(
            "GraphQL unclosed braces",
            graphQl,
            "query Q {\n" + "  a(b: {c: [\n".repeat(30_000) + "type X { a: Int }\n",
        )
        val blanks = " ".repeat(80_000)
        assertFast("GraphQL blanks", graphQl, "a${blanks}b${blanks}c\n$blanks:$blanks(\n")
    }
}
