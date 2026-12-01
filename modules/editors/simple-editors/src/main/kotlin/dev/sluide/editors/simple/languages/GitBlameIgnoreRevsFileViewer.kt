package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows `.git-blame-ignore-revs`, the commits `git blame` skips, with comments and commit hashes highlighted. */
@Component
class GitBlameIgnoreRevsFileViewer :
    CodeFileViewer(
        emptySet(),
        RSyntaxHighlighter.blameIgnoreRevs,
        CommentSyntax.HASH,
        names = setOf(".git-blame-ignore-revs"),
    )
