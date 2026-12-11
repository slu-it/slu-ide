package dev.sluide.editors.area

import dev.sluide.editors.core.EditableFileView
import dev.sluide.editors.core.TextDiff
import java.io.IOException
import java.nio.file.Path

/**
 * Asks [diffOf] for the diff of [openFile] and, once it answers, marks its changes in the editor; a diff shown
 * follows it, or gives way to the editor once there is no diff anymore. Until then the old markers stay. An answer
 * is dropped if the tab was closed or asked again meanwhile. [diffOf] (git) is only asked for files shown as text.
 */
internal fun EditorArea.showChanges(openFile: OpenFile) {
    val editor = openFile.editor as? EditableFileView ?: return
    if (!openFile.showsDiffs) return
    val request = ++openFile.diffRequests
    diffOf(openFile.path) answer@{ diff ->
        if (request != openFile.diffRequests || openFile !in editorTabs.tabs) return@answer
        openFile.diff.set(diff)
        editor.showChanges(diff)
        val diffView = openFile.diffView ?: return@answer
        if (diff == null) return@answer hideDiff(openFile)
        try {
            diffView.show(titled(openFile, diff))
        } catch (e: IOException) {
            // Keep showing the last diff; the next change will try again.
            warn("Cannot update the diff of", openFile.path, e)
        }
    }
}

internal fun EditorArea.showDiff(openFile: OpenFile) {
    val diff = openFile.diff.get() ?: return
    val diffView =
        try {
            fileViewers.openDiff(openFile.path, titled(openFile, diff))
        } catch (e: IOException) {
            warn("Cannot show the diff of", openFile.path, e)
            null
        } ?: return
    diffView.onBack = { hideDiff(openFile) }
    val focused = scene?.focusOwner
    openFile.focusInEditor = focused?.takeIf { it.isInside(openFile.editor.node) }
    openFile.diffView = diffView
    diffView.node.requestFocus()
}

/** Shows the diff of the open [file] in its tab, at the change at its [line], e.g. for a clicked change marker. */
internal fun EditorArea.showChangesAt(
    file: Path,
    line: Int,
) {
    val openFile = editorTabs.find(file.toAbsolutePath().normalize()) ?: return
    editorTabs.select(openFile)
    if (openFile.diffView == null) showDiff(openFile)
    openFile.diffView?.jumpToChangeAt(line)
}

/**
 * Shows the editor of [openFile] again. If the diff had the focus, the editor gets it: where it was when the diff
 * was shown, or its text.
 */
internal fun EditorArea.hideDiff(openFile: OpenFile) {
    val diffView = openFile.diffView ?: return
    val diffFocused = scene?.focusOwner?.isInside(diffView.node) == true
    openFile.diffView = null
    if (!diffFocused) return
    val focus = openFile.focusInEditor?.takeIf { it.scene != null && it.isInside(openFile.editor.node) }
    if (focus != null) focus.requestFocus() else openFile.editor.focusText()
}

/** [diff], whose current side is the file as saved, saying so while the editor has unsaved changes. */
internal fun EditorArea.titled(
    openFile: OpenFile,
    diff: TextDiff,
) = if (openFile.isDirty) diff.copy(currentTitle = "${diff.currentTitle} (saved)") else diff
