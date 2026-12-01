package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Lua sources (`.lua`, scripts with a `lua` shebang) with syntax highlighting. */
@Component
class LuaFileViewer :
    CodeFileViewer(
        setOf("lua"),
        RSyntaxHighlighter.lua,
        CommentSyntax.LUA,
        interpreters = setOf("lua"),
    )
