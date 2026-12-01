package dev.sluide.editors.simple.highlight

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.SyntaxHighlighters
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertSame

/** The [SyntaxHighlighters] built by Spring from this module's `LanguageHighlighters` beans. */
class LanguageHighlightersTest {
    private val context =
        AnnotationConfigApplicationContext().apply {
            scan("dev.sluide.editors.core.highlight", "dev.sluide.editors.simple.highlight")
            register(SyntaxHighlighters::class.java)
            refresh()
        }

    private val registry = context.getBean(SyntaxHighlighters::class.java)

    @AfterTest
    fun close() = context.close()

    @Test
    fun `each bean's languages have its highlighters, aliases sharing the instance`() {
        val expected =
            mapOf(
                "java" to CoreHighlighters.java,
                "kt" to CoreHighlighters.kotlin,
                "yml" to CoreHighlighters.yaml,
                "svg" to CoreHighlighters.xml,
                "jsonc" to CoreHighlighters.json,
                "jsonl" to CoreHighlighters.json,
                "dotenv" to CoreHighlighters.env,
            )
        for ((id, highlighter) in expected) assertSame(highlighter, registry.forLanguage(id), id)
    }
}
