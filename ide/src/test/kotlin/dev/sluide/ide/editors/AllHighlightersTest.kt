package dev.sluide.ide.editors

import kotlin.test.Test
import kotlin.test.assertEquals

/** The languages of all modules' `LanguageHighlighters`, as the application's registry has them. */
class AllHighlightersTest {
    @Test
    fun `the registry knows exactly these languages and aliases`() {
        assertEquals(IDS, AllHighlighters.registry.ids.sorted())
    }

    private companion object {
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
