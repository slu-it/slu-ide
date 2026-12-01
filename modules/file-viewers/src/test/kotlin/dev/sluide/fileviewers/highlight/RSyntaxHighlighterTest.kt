package dev.sluide.fileviewers.highlight

import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.fileviewers.TestHighlighters
import kotlin.test.Test
import kotlin.test.assertSame

/** The registry's fence names, for the languages of editor-core and of file-viewers. */
class RSyntaxHighlighterTest {
    @Test
    fun `fence names map to their highlighters`() {
        val expected =
            mapOf(
                RSyntaxHighlighter.groovy to listOf("groovy", "gradle"),
                RSyntaxHighlighter.sql to listOf("sql"),
                RSyntaxHighlighter.ruby to listOf("ruby", "rb"),
                RSyntaxHighlighter.php to listOf("php"),
                RSyntaxHighlighter.perl to listOf("perl", "pl"),
                RSyntaxHighlighter.lua to listOf("lua"),
                RSyntaxHighlighter.clojure to listOf("clojure", "clj", "edn"),
                RSyntaxHighlighter.lisp to listOf("lisp", "elisp", "emacs-lisp", "scheme", "racket"),
                RSyntaxHighlighter.tcl to listOf("tcl"),
                RSyntaxHighlighter.batch to listOf("batch", "bat", "cmd", "batchfile", "dosbatch"),
                RSyntaxHighlighter.shell to listOf("bash", "sh", "shell", "zsh"),
                RSyntaxHighlighter.powerShell to listOf("powershell", "ps1", "pwsh"),
                RSyntaxHighlighter.dockerfile to listOf("dockerfile", "docker"),
                RSyntaxHighlighter.makefile to listOf("makefile", "make"),
                RSyntaxHighlighter.ini to listOf("ini", "cfg", "conf", "editorconfig", "gitconfig"),
                RSyntaxHighlighter.ignoreFile to listOf("gitignore"),
                RSyntaxHighlighter.sshConfig to listOf("ssh-config"),
                RSyntaxHighlighter.caddyfile to listOf("caddyfile"),
                RSyntaxHighlighter.env to listOf("dotenv", "env"),
                MarkupLanguages.mermaid to listOf("mermaid", "mmd"),
                MarkupLanguages.plantuml to listOf("plantuml", "puml"),
                KqlHighlighter to listOf("kql", "kusto", "csl"),
                GraphQlHighlighter to listOf("graphql", "gql"),
                TomlHighlighter to listOf("toml"),
                BicepHighlighter to listOf("bicep"),
                HclHighlighter to listOf("hcl", "terraform", "tf", "tfvars"),
                RSyntaxHighlighter.c to listOf("c"),
                RSyntaxHighlighter.cpp to listOf("cpp", "c++", "cxx", "h", "hpp"),
                RSyntaxHighlighter.csharp to listOf("csharp", "cs", "c#"),
                RSyntaxHighlighter.go to listOf("go", "golang"),
                RSyntaxHighlighter.goMod to listOf("gomod", "go.mod", "go.work"),
                RSyntaxHighlighter.rust to listOf("rust", "rs"),
                RSyntaxHighlighter.d to listOf("d"),
                RSyntaxHighlighter.scala to listOf("scala"),
                RSyntaxHighlighter.dart to listOf("dart"),
                RSyntaxHighlighter.visualBasic to listOf("vb", "vbnet", "vbscript"),
                RSyntaxHighlighter.pascal to listOf("pascal", "delphi", "pas"),
                RSyntaxHighlighter.fortran to listOf("fortran", "f90"),
                RSyntaxHighlighter.assembler to listOf("asm", "nasm", "x86asm"),
                RSyntaxHighlighter.vhdl to listOf("vhdl"),
                RSyntaxHighlighter.protobuf to listOf("protobuf", "proto"),
                RSyntaxHighlighter.latex to listOf("latex", "tex"),
                RSyntaxHighlighter.handlebars to listOf("handlebars", "hbs", "mustache"),
                RSyntaxHighlighter.jsp to listOf("jsp"),
                RSyntaxHighlighter.dtd to listOf("dtd"),
                RSyntaxHighlighter.htaccess to listOf("htaccess", "apacheconf"),
            )
        for ((highlighter, names) in expected) {
            for (name in names) {
                assertSame(highlighter, TestHighlighters.of(name), "fence name $name")
            }
        }
    }
}
