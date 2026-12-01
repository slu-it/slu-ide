package dev.sluide.editors.core.highlight

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.LanguageHighlighter
import dev.sluide.editors.core.LanguageHighlighters
import dev.sluide.editors.core.SyntaxHighlighter
import org.springframework.stereotype.Component

/** The [CoreHighlighters] by their fence languages and aliases (` ```kt `, ` ```yml `). */
@Component
internal class CoreLanguageHighlighters : LanguageHighlighters {
    override fun languages(): List<LanguageHighlighter> =
        with(CoreHighlighters) {
            listOf(
                language(java, "java"),
                language(c, "c"),
                language(cpp, "cpp", "c++", "cxx", "h", "hpp"),
                language(csharp, "csharp", "cs", "c#"),
                language(go, "go", "golang"),
                language(goMod, "gomod", "go.mod", "go.work"),
                language(rust, "rust", "rs"),
                language(d, "d"),
                language(scala, "scala"),
                language(dart, "dart"),
                language(visualBasic, "vb", "vbnet", "vbscript"),
                language(pascal, "pascal", "delphi", "pas"),
                language(fortran, "fortran", "f90"),
                language(assembler, "asm", "nasm", "x86asm"),
                language(vhdl, "vhdl"),
                language(kotlin, "kotlin", "kt", "kts"),
                language(groovy, "groovy", "gradle"),
                language(python, "python", "py"),
                language(ruby, "ruby", "rb"),
                language(php, "php"),
                language(perl, "perl", "pl"),
                language(lua, "lua"),
                language(clojure, "clojure", "clj", "edn"),
                language(lisp, "lisp", "elisp", "emacs-lisp", "scheme", "racket"),
                language(tcl, "tcl"),
                language(batch, "batch", "bat", "cmd", "batchfile", "dosbatch"),
                language(javaScript, "javascript", "js", "mjs", "cjs"),
                language(javaScriptReact, "jsx"),
                language(typeScript, "typescript", "ts"),
                language(typeScriptReact, "tsx"),
                language(json, "json", "jsonc", "json5", "jsonl", "ndjson"),
                language(xml, "xml", "svg"),
                language(html, "html"),
                language(protobuf, "protobuf", "proto"),
                language(latex, "latex", "tex"),
                language(handlebars, "handlebars", "hbs", "mustache"),
                language(jsp, "jsp"),
                language(dtd, "dtd"),
                language(htaccess, "htaccess", "apacheconf"),
                language(singleFileComponent, "vue", "svelte"),
                language(yaml, "yaml", "yml"),
                language(css, "css"),
                language(scss, "scss"),
                language(sass, "sass"),
                language(less, "less"),
                language(sql, "sql"),
                language(shell, "bash", "sh", "shell", "zsh", "ksh"),
                language(powerShell, "powershell", "ps1", "pwsh"),
                language(dockerfile, "dockerfile", "docker", "containerfile"),
                language(makefile, "makefile", "make", "mk"),
                language(ini, "ini", "cfg", "conf", "editorconfig", "gitconfig"),
                language(properties, "properties"),
                language(codeowners, "codeowners"),
                language(gitattributes, "gitattributes"),
                language(mailmap, "mailmap"),
                language(ignoreFile, "gitignore"),
                language(sshConfig, "ssh-config", "sshconfig", "ssh_config", "sshd_config"),
                language(caddyfile, "caddyfile", "caddy"),
                language(env, "dotenv", "env"),
            )
        }
}

/** [highlighter] under its canonical [id] and its [aliases]. */
private fun language(
    highlighter: SyntaxHighlighter,
    id: String,
    vararg aliases: String,
) = LanguageHighlighter(setOf(id, *aliases), highlighter)
