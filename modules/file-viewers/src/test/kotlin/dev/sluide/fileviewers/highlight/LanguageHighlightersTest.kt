package dev.sluide.fileviewers.highlight

import dev.sluide.fileviewers.HighlightSpan
import dev.sluide.fileviewers.LanguageHighlighter
import dev.sluide.fileviewers.LanguageHighlighters
import dev.sluide.fileviewers.SyntaxHighlighter
import dev.sluide.fileviewers.SyntaxHighlighters
import dev.sluide.fileviewers.TokenStyle
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.util.function.Supplier
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The [SyntaxHighlighters] built by Spring from this module's `LanguageHighlighters` beans knows every fence language
 * that [MarkupLanguages.forLanguage] knows, with the same highlighters.
 */
class LanguageHighlightersTest {
    private val context =
        AnnotationConfigApplicationContext().apply {
            scan("dev.sluide.fileviewers.highlight")
            register(SyntaxHighlighters::class.java)
            refresh()
        }

    private val registry = context.getBean(SyntaxHighlighters::class.java)

    @AfterTest
    fun close() = context.close()

    @Test
    fun `every fence language has the highlighter it had`() {
        for (id in FENCE_LANGUAGES) {
            val highlighter = assertNotNull(registry.forLanguage(id), id)
            assertSame(MarkupLanguages.forLanguage(id), highlighter, id)
        }
    }

    @Test
    fun `the registry knows the fence languages and Markdown's, no others`() {
        assertEquals(FENCE_LANGUAGES.toSet() + setOf("markdown", "md", "mdx"), registry.ids)
    }

    @Test
    fun `Markdown and MDX fences are highlighted by any module's language`() {
        // Only the registry knows COBOL: a fence highlighted by MarkupLanguages.forLanguage would stay a string.
        val cobol = SyntaxHighlighter { listOf(HighlightSpan(0, it.length, TokenStyle.KEYWORD)) }
        AnnotationConfigApplicationContext().use { withCobol ->
            withCobol.scan("dev.sluide.fileviewers.highlight")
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
    fun `Markdown and MDX highlight their fences, nested Markdown included, as they did`() {
        for ((id, old) in listOf(
            "markdown" to MarkupLanguages.markdown,
            "md" to MarkupLanguages.markdown,
            "mdx" to MarkupLanguages.mdx,
        )) {
            val highlighter = assertNotNull(registry.forLanguage(id), id)
            assertEquals(old.highlight(DOCUMENT), highlighter.highlight(DOCUMENT), id)
        }
        assertSame(registry.forLanguage("markdown"), registry.forLanguage("md"))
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

        /** The languages of [MarkupLanguages.forLanguage]'s `when`, but Markdown's and MDX's. */
        val FENCE_LANGUAGES =
            """
            java c cpp c++ cxx h hpp csharp cs c# go golang gomod go.mod go.work rust rs d scala dart vb vbnet vbscript
            pascal delphi pas fortran f90 asm nasm x86asm vhdl kotlin kt kts groovy gradle python py ruby rb php perl pl
            lua clojure clj edn lisp elisp emacs-lisp scheme racket tcl batch bat cmd batchfile dosbatch javascript js
            mjs cjs jsx typescript ts tsx json jsonc xml svg html protobuf proto latex tex handlebars hbs mustache jsp dtd
            htaccess apacheconf vue svelte yaml yml css scss sass less sql kql kusto csl graphql gql bash sh shell zsh
            ksh powershell ps1 pwsh dockerfile docker containerfile makefile make mk ini cfg conf editorconfig gitconfig
            properties json5 jsonl ndjson codeowners gitattributes mailmap gitignore ssh-config sshconfig ssh_config
            sshd_config caddyfile caddy mermaid mmd plantuml puml bicep bicepparam hcl terraform tf tfvars dotenv env toml
            """.trim().split(Regex("""\s+"""))
    }
}
