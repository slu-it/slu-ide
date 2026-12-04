package dev.sluide.gitlog

import dev.sluide.git.GitChangedFile
import dev.sluide.git.GitCommit
import dev.sluide.gitlog.ui.GitLogIcons
import dev.sluide.gitlog.ui.contextMenuIcon
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import java.nio.file.Path

/**
 * The [askClaude] seam of one git log view and the "Ask Claude" submenus built from it (ADR 0205); the commit table and
 * the changed files pane read it when a menu opens, so it may be set at any time. [root] is the repository's work tree.
 */
internal class AskClaudeMenus(
    private val root: () -> Path?,
) {
    var askClaude: GitLogAskClaude? = null

    /** The request for [commits] in table order, or for the one commit's [file]; `null` for none or without a repository. */
    fun request(
        commits: List<GitCommit>,
        file: GitChangedFile? = null,
    ): CommitExplainRequest? {
        val root = root() ?: return null
        if (commits.isEmpty()) return null
        return CommitExplainRequest(
            root,
            commits.map { ExplainCommit(it.hash, it.subject, it.parents.size > 1) },
            file?.path,
            file?.oldPath,
        )
    }

    /**
     * The submenu `menuId` with the one item `itemId` named [action] for [request], or `null` where Ask Claude is not
     * shown ([askClaudeEntry]).
     */
    fun menu(
        menuId: String,
        itemId: String,
        action: String,
        request: CommitExplainRequest?,
    ): Menu? {
        val seam = askClaude ?: return null
        val asked = request ?: return null
        val entry = askClaudeEntry(action, seam, asked) ?: return null
        val item =
            MenuItem(entry.text).apply {
                id = itemId
                isMnemonicParsing = false
                isDisable = !entry.enabled
                setOnAction { seam.explain(asked) }
            }
        return Menu("Ask Claude", contextMenuIcon(GitLogIcons.askClaude)).apply {
            id = menuId
            items.add(item)
        }
    }
}
