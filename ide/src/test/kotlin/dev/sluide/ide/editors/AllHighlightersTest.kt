package dev.sluide.ide.editors

import dev.sluide.editors.core.TokenStyle
import dev.sluide.editors.core.highlight.Highlighted
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals

/** The languages of all modules' `LanguageHighlighters`, as the application's registry has them. */
class AllHighlightersTest {
    @Test
    fun `the registry knows exactly these languages and aliases`() {
        assertEquals(IDS, AllHighlighters.registry.ids.sorted())
    }

    @Test
    fun `a Markdown fence is highlighted by the TOML module's highlighter`() {
        // The Markdown highlighter (markdown-editor) finds TOML (toml-editor) only through the registry.
        val markdown =
            Highlighted("# Config\n\n```toml\n[tool.ruff]\nline-length = 120\n```\n", AllHighlighters.of("markdown"))
        markdown.assertExactly(TokenStyle.TYPE, "[tool.ruff]")
        markdown.assertExactly(TokenStyle.PROPERTY, "line-length")
        markdown.assertExactly(TokenStyle.NUMBER, "120")
    }

    @ParameterizedTest
    @ValueSource(strings = ["puml", "plantuml"])
    fun `Markdown code fences use the PlantUML highlighter`(name: String) {
        val markdown = Highlighted("# D\n\n```$name\n@startuml\nA -> B\n```\n", AllHighlighters.of("markdown"))
        markdown.assertExactly(TokenStyle.KEYWORD, "@startuml")
        markdown.assertExactly(TokenStyle.OPERATOR, "->")
    }

    @Test
    fun `mermaid code fences use Mermaid's highlighter`() {
        val markdown = Highlighted("# Flow\n\n```mermaid\ngraph LR\n  A --> B\n```\n", AllHighlighters.of("markdown"))
        markdown.assertExactly(TokenStyle.KEYWORD, "graph")
        markdown.assertExactly(TokenStyle.OPERATOR, "-->")
    }

    @Test
    fun `bicep code fences use Bicep's highlighter`() {
        val markdown = Highlighted("# Infra\n\n```bicep\nparam name string\n```\n", AllHighlighters.of("markdown"))
        markdown.assertExactly(TokenStyle.KEYWORD, "param")
    }

    @ParameterizedTest
    @ValueSource(strings = ["asciidoc", "adoc"])
    fun `AsciiDoc source blocks use the TOML module's highlighter`(name: String) {
        // The AsciiDoc highlighter (asciidoc-editor) finds TOML (toml-editor) only through the registry.
        val doc = Highlighted("[source,toml]\n----\n[tool.ruff]\nline-length = 120\n----\n", AllHighlighters.of(name))
        doc.assertExactly(TokenStyle.TYPE, "[tool.ruff]")
        doc.assertExactly(TokenStyle.PROPERTY, "line-length")
        doc.assertExactly(TokenStyle.NUMBER, "120")
    }

    @Test
    fun `AsciiDoc plantuml blocks use the PlantUML highlighter`() {
        val doc = Highlighted("[plantuml]\n----\n@startuml\nA -> B\n@enduml\n----\n", AllHighlighters.of("asciidoc"))
        doc.assertExactly(TokenStyle.KEYWORD, "@startuml")
        doc.assertExactly(TokenStyle.OPERATOR, "->")
    }

    @Test
    fun `AsciiDoc mermaid blocks use Mermaid's highlighter`() {
        val doc = Highlighted("[mermaid]\n----\ngraph LR\n  A --> B\n----\n", AllHighlighters.of("asciidoc"))
        doc.assertExactly(TokenStyle.KEYWORD, "graph")
        doc.assertExactly(TokenStyle.OPERATOR, "-->")
    }

    @Test
    fun `an asciidoc Markdown fence is highlighted by the AsciiDoc highlighter`() {
        // The Markdown highlighter (markdown-editor) finds AsciiDoc (asciidoc-editor) only through the registry.
        val markdown =
            Highlighted("# Doc\n\n```asciidoc\n== Title\n\nSome *bold* text\n```\n", AllHighlighters.of("markdown"))
        markdown.assertExactly(TokenStyle.KEYWORD, "== Title")
        markdown.assertExactly(TokenStyle.KEYWORD, "*bold*")
    }

    private companion object {
        /** Every language id and alias of the registry, sorted. */
        val IDS =
            """
            adoc apacheconf asciidoc asm bash bat batch batchfile bicep bicepparam c c# c++ caddy caddyfile cfg cjs clj clojure cmd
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
