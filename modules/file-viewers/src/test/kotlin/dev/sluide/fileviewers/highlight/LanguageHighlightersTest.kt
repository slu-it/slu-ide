package dev.sluide.fileviewers.highlight

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.HighlightSpan
import dev.sluide.editors.core.LanguageHighlighter
import dev.sluide.editors.core.LanguageHighlighters
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.TokenStyle
import dev.sluide.editors.core.highlight.Highlighted
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.util.function.Supplier
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The [SyntaxHighlighters] built by Spring from this module's `LanguageHighlighters` beans. */
class LanguageHighlightersTest {
    private val context =
        AnnotationConfigApplicationContext().apply {
            scan("dev.sluide.editors.core.highlight", "dev.sluide.fileviewers.highlight")
            register(SyntaxHighlighters::class.java)
            refresh()
        }

    private val registry = context.getBean(SyntaxHighlighters::class.java)

    @AfterTest
    fun close() = context.close()

    @Test
    fun `the registry knows exactly these languages and aliases`() {
        assertEquals(IDS, registry.ids.sorted())
    }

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
                "mmd" to MarkupLanguages.mermaid,
                "puml" to MarkupLanguages.plantuml,
                "bicepparam" to BicepHighlighter,
                "bicep" to BicepHighlighter,
                "kusto" to KqlHighlighter,
                "gql" to GraphQlHighlighter,
                "tf" to HclHighlighter,
                "toml" to TomlHighlighter,
            )
        for ((id, highlighter) in expected) assertSame(highlighter, registry.forLanguage(id), id)
        assertSame(registry.forLanguage("markdown"), registry.forLanguage("md"))
    }

    @Test
    fun `Markdown and MDX fences are highlighted by any module's language`() {
        // Only the registry knows COBOL: a fence highlighted by a fixed set of languages would stay a string.
        val cobol = SyntaxHighlighter { listOf(HighlightSpan(0, it.length, TokenStyle.KEYWORD)) }
        AnnotationConfigApplicationContext().use { withCobol ->
            withCobol.scan("dev.sluide.editors.core.highlight", "dev.sluide.fileviewers.highlight")
            withCobol.register(SyntaxHighlighters::class.java)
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

        /** Every language id and alias of the registry, sorted. */
        val IDS =
            """
            apacheconf asm bash bat batch batchfile bicep bicepparam c c# c++ caddy caddyfile cfg cjs clj clojure cmd
            codeowners conf containerfile cpp cs csharp csl css cxx d dart delphi docker dockerfile dosbatch dotenv dtd
            editorconfig edn elisp emacs-lisp env f90 fortran gitattributes gitconfig gitignore go go.mod go.work golang
            gomod gql gradle graphql groovy h handlebars hbs hcl hpp htaccess html ini java javascript js json json5
            jsonc jsonl jsp jsx kotlin kql ksh kt kts kusto latex less lisp lua mailmap make makefile markdown md mdx
            mermaid mjs mk mmd mustache nasm ndjson pas pascal perl php pl plantuml powershell properties proto protobuf
            ps1 puml pwsh py python racket rb rs ruby rust sass scala scheme scss sh shell sql ssh-config ssh_config
            sshconfig sshd_config svelte svg tcl terraform tex tf tfvars toml ts tsx typescript vb vbnet vbscript vhdl
            vue x86asm xml yaml yml zsh
            """.trimIndent().split(Regex("""\s+"""))
    }
}
