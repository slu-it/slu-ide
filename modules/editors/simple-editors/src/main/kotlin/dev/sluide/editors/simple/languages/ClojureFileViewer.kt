package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Clojure sources (`.clj`, `.cljs`, `.cljc`, `.edn`) with syntax highlighting. */
@Component
class ClojureFileViewer :
    CodeFileViewer(
        setOf("clj", "cljs", "cljc", "edn"),
        RSyntaxHighlighter.clojure,
        CommentSyntax.SEMICOLON,
    )
