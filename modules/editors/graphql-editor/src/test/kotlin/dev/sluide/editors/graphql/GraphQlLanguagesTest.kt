package dev.sluide.editors.graphql

import dev.sluide.editors.core.SyntaxHighlighters
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertSame

/** The [SyntaxHighlighters] built by Spring from this module's `LanguageHighlighters` bean. */
class GraphQlLanguagesTest {
    private val context =
        AnnotationConfigApplicationContext().apply {
            scan("dev.sluide.editors.core.highlight", "dev.sluide.editors.graphql")
            register(SyntaxHighlighters::class.java)
            refresh()
        }

    private val registry = context.getBean(SyntaxHighlighters::class.java)

    @AfterTest
    fun close() = context.close()

    @Test
    fun `fence names map to the GraphQL highlighter, aliases sharing the instance`() {
        for (name in listOf("graphql", "gql")) {
            assertSame(GraphQlHighlighter, registry.forLanguage(name), "fence name $name")
        }
    }
}
