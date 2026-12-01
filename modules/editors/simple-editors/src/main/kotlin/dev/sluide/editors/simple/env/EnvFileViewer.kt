package dev.sluide.editors.simple.env

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/**
 * Shows `.env` files (`.env`, `.env.*`, `*.env`) highlighted, with their values masked ([EnvValueMasks]). Being a
 * [CodeFileViewer], its files get change markers and highlighted diffs like code; the diff shows the values.
 */
@Component
class EnvFileViewer :
    CodeFileViewer(
        setOf("env"),
        CoreHighlighters.env,
        CommentSyntax.HASH,
        namePatterns = listOf(Regex("""\.env\..+""")),
    ) {
    override fun extend(editor: ExtensibleCodeEditor): AutoCloseable = EnvValueMasks(editor)
}
