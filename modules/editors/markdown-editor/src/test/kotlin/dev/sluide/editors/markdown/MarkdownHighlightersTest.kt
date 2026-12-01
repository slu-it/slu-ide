package dev.sluide.editors.markdown

import dev.sluide.editors.core.HighlightSpan
import dev.sluide.editors.core.LanguageHighlighter
import dev.sluide.editors.core.LanguageHighlighters
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.TokenStyle
import dev.sluide.editors.core.highlight.Highlighted
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.util.function.Supplier
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The Markdown and MDX highlighters in the [SyntaxHighlighters] that Spring builds from the beans. */
class MarkdownHighlightersTest {
    private val registry = TestHighlighters.registry

    @Test
    fun `md is an alias of markdown`() {
        assertSame(registry.forLanguage("markdown"), registry.forLanguage("md"))
    }

    @Test
    fun `Markdown and MDX fences are highlighted by any module's language`() {
        // Only the registry knows COBOL: a fence highlighted by a fixed set of languages would stay a string.
        val cobol = SyntaxHighlighter { listOf(HighlightSpan(0, it.length, TokenStyle.KEYWORD)) }
        AnnotationConfigApplicationContext().use { withCobol ->
            withCobol.scan("dev.sluide.editors.core.highlight")
            withCobol.register(MarkdownHighlighters::class.java, SyntaxHighlighters::class.java)
            withCobol.registerBean(
                "cobolHighlighters",
                LanguageHighlighters::class.java,
                Supplier { LanguageHighlighters { listOf(LanguageHighlighter(setOf("cobol"), cobol)) } },
            )
            withCobol.refresh()
            val registry = withCobol.getBean(SyntaxHighlighters::class.java)
            val text = "```cobol\nDISPLAY 'HI'.\n```\n"
            val code = "DISPLAY 'HI'.\n"
            val start = text.indexOf(code)

            for (id in listOf("markdown", "mdx")) {
                val spans = assertNotNull(registry.forLanguage(id), id).highlight(text)
                assertTrue(HighlightSpan(start, start + code.length, TokenStyle.KEYWORD) in spans, "$id: $spans")
            }
        }
    }

    @Test
    fun `Markdown and MDX highlight their fences, nested Markdown included`() {
        for (id in listOf("markdown", "md", "mdx")) {
            val highlighted = Highlighted(DOCUMENT, assertNotNull(registry.forLanguage(id), id))
            assertTrue(TokenStyle.KEYWORD in highlighted.stylesOf("val"), "$id: Kotlin fence")
            assertTrue(TokenStyle.KEYWORD in highlighted.stylesOf("fun"), "$id: Kotlin in a Markdown fence")
        }
        assertTrue(TokenStyle.KEYWORD in Highlighted(DOCUMENT, registry.forLanguage("mdx")!!).stylesOf("import"))
        assertTrue(TokenStyle.KEYWORD !in Highlighted(DOCUMENT, registry.forLanguage("md")!!).stylesOf("import"))
    }

    private companion object {
        /** Front matter, an MDX import, a Kotlin fence and a Markdown fence with a Kotlin fence in it. */
        val DOCUMENT =
            """
            |---
            |title: "Fences"
            |draft: true
            |---
            |import Chart from './chart'
            |
            |# Code
            |
            |```kotlin
            |val answer = 42 // the answer
            |```
            |
            |````markdown
            |Some **bold** text.
            |
            |```kotlin
            |fun main() = println("hi")
            |```
            |````
            """.trimMargin()
    }
}
