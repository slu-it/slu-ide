package dev.sluide.gitlog

import dev.sluide.gitlog.actions.RefActions
import dev.sluide.gitlog.area.CommitDiffs
import dev.sluide.gitlog.area.CommitNavigation
import dev.sluide.gitlog.area.CompareBar
import dev.sluide.gitlog.area.GO_TO
import dev.sluide.gitlog.branches.BranchesPane
import dev.sluide.gitlog.branches.branchCommands
import dev.sluide.gitlog.branches.branchMenus
import dev.sluide.gitlog.data.GitLogPages
import dev.sluide.gitlog.data.GitLogReaders
import dev.sluide.gitlog.data.SHORT_HASH
import dev.sluide.gitlog.details.ChangedFilesPane
import dev.sluide.gitlog.details.CommitDetailsPane
import dev.sluide.gitlog.filter.FilterBar
import dev.sluide.gitlog.operations.PendingBar
import dev.sluide.gitlog.table.CommitTable
import dev.sluide.gitlog.ui.SharedSplit
import dev.sluide.gitlog.ui.contains
import javafx.geometry.Orientation
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination
import javafx.scene.input.KeyEvent
import javafx.scene.layout.BorderPane
import javafx.scene.layout.VBox

/**
 * The panes of [GitLogView]'s area, built from its components: the commits with their bars, the changed files and
 * details of the selected commit, and the branches pane, in the splits the area shows. [reviewBranch] asks to review a
 * branch (the view's `onReview`).
 */
internal class GitLogPanes(
    pages: GitLogPages,
    readers: GitLogReaders,
    ask: AskClaudeMenus,
    table: CommitTable,
    filterBar: FilterBar,
    compareBar: CompareBar,
    pendingBar: PendingBar,
    actions: RefActions,
    diffs: CommitDiffs,
    navigation: CommitNavigation,
    reviewBranch: (String) -> Unit,
) {
    /** The filter bar, the bar of a comparison and the bar of a cherry-pick or revert in progress above the table. */
    internal val commitsPane =
        BorderPane(table).apply {
            styleClass += "git-log-commits"
            top = VBox(filterBar, compareBar, pendingBar)
        }

    /** The details of the selected commit. */
    internal val detailsPane =
        CommitDetailsPane(readers.details.state, readers.commitBranches.state).apply {
            openCommit = { hash -> navigation.goToCommit(hash, hash.take(SHORT_HASH)) }
        }

    /** The files the selected commit changed. */
    internal val changesPane = ChangedFilesPane(readers.details.files, ask)

    /** The changed files above the details, half and half at first. */
    internal val side =
        SharedSplit(changesPane, detailsPane, 0.5, Orientation.VERTICAL).apply { styleClass += "git-log-side" }

    /** What the branch menus do (ADR 0041, 0043, 0044, 0063). */
    internal val branchCommands =
        branchCommands(actions, compareBar, diffs, filterBar).apply {
            review = reviewBranch
        }

    /** The branches, left of the commits (ADR 0040). */
    internal val branchesPane =
        BranchesPane().apply {
            navigate = navigation::navigateTo
            moved = navigation::branchMoved
            commands = branchCommands
            writing.bind(actions.running)
            busy.bind(pendingBar.busy)
        }

    init {
        // The table was built before the commands; its menu asks when it opens.
        table.branchMenus = branchMenus(pages, actions.running::get, pendingBar.busy::get, branchCommands)
    }

    /** The filters and the table and, at first in the right 30 %, the changed files and details ([SharedSplit]). */
    internal val inner = SharedSplit(commitsPane, side, 0.7).apply { styleClass += "git-log-inner" }

    /** The branches pane, while shown at first in the left 20 %, and the rest ([SharedSplit]). */
    internal val body =
        SharedSplit(branchesPane, inner, 0.2).apply {
            styleClass += "git-log-body"
            // A filter, so that no control in the body handles it first.
            addEventFilter(KeyEvent.KEY_PRESSED) { event ->
                if (FIND.match(event)) {
                    if (branchesPane.contains(event.target)) branchesPane.focusSearch() else filterBar.focusText()
                    event.consume()
                } else if (GO_TO.match(event)) {
                    navigation.openGoTo()
                    event.consume()
                }
            }
        }
}

private val FIND = KeyCodeCombination(KeyCode.F, KeyCombination.SHORTCUT_DOWN)
