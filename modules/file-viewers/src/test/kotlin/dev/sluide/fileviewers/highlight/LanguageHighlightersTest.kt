package dev.sluide.fileviewers.highlight

import dev.sluide.fileviewers.SyntaxHighlighters
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertSame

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

    private companion object {
        /** The languages of [MarkupLanguages.forLanguage]'s `when`, but Markdown's. */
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
