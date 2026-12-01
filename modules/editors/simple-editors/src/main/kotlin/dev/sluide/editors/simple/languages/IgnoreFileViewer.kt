package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.simple.ignore.GitignoreDots
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/**
 * Shows ignore files (`.gitignore`, `.dockerignore`, `.npmignore`, `.prettierignore`, `.eslintignore`, `.helmignore`)
 * with their comments, negations and wildcards highlighted. Matched by extension, so templates like `Python.gitignore`
 * and a Dockerfile's own `Dockerfile.dockerignore` open here too.
 */
@Component
class IgnoreFileViewer :
    CodeFileViewer(
        setOf("gitignore", "dockerignore", "npmignore", "prettierignore", "eslintignore", "helmignore"),
        CoreHighlighters.ignoreFile,
        CommentSyntax.HASH,
    ) {
    /** A file opened as exactly `.gitignore` shows which lines have an effect ([GitignoreDots]). */
    override fun extend(editor: ExtensibleCodeEditor): AutoCloseable {
        val name =
            editor.file.value.fileName
                .toString()
        return if (name == GITIGNORE) GitignoreDots(editor) else AutoCloseable {}
    }

    private companion object {
        const val GITIGNORE = ".gitignore"
    }
}
