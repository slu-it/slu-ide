package dev.sluide.editors.area

import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.FileViewers
import java.io.IOException
import java.nio.file.Path

/**
 * Opens a new tab for [path], which is not open, with the first viewer that can show it, selected if [select];
 * `null` if no viewer can show or read it, or [accept] rejects its view, which is then disposed. With [right] the tab
 * opens on that side as [EditorArea.openOnSide] does, and [select] does not count. With [sourceOnly] the view is the
 * one for an open the user did not ask for ([FileViewers.openSourceOnly]), and the tab keeps it so
 * ([OpenFile.sourceOnly]).
 */
internal fun EditorArea.openTab(
    path: Path,
    select: Boolean,
    right: Boolean? = null,
    sourceOnly: Boolean = false,
    accept: (FileView) -> Boolean = { true },
): OpenFile? {
    val found = fileViewers.viewerFor(path) ?: return null
    val (viewer, view) =
        try {
            if (sourceOnly) fileViewers.openSourceOnly(found, path) ?: return null else found to found.open(path)
        } catch (e: IOException) {
            warn("Cannot open", path, e)
            return null
        }
    if (!accept(view)) return null.also { view.dispose() }
    val showsDiffs = fileViewers.showsDiffs(viewer)
    val openFile =
        if (right == null) {
            editorTabs.open(path, hosted(view), showsDiffs, viewer, select, sourceOnly)
        } else {
            OpenFile(path, hosted(view), showsDiffs, viewer, sourceOnly).also { openOnSide(it, right) }
        }
    showChanges(openFile)
    watch(openFile)
    return openFile
}

internal fun EditorArea.follow(
    openFile: OpenFile,
    path: Path,
) {
    editorTabs.find(path)?.let { existing ->
        // Its file was deleted; now there is one again, maybe with other text than the tab kept.
        onChangedOnDisk(existing)
        if (openFile.isDirty) onChangedOnDisk(openFile) else editorTabs.close(openFile)
        return
    }
    val viewer = fileViewers.viewerFor(path)
    if ((viewer === openFile.viewer || openFile.isDirty) && openFile.editor.moved(path)) {
        openFile.path = path
        // The diff shown, and the one to show until the new path's arrives, is of the old path.
        hideDiff(openFile)
        openFile.diff.set(null)
        watch(openFile)
        showChanges(openFile)
        return
    }
    // Unsaved changes stay with the old path, where the file is gone: the view says so, saving recreates it.
    if (openFile.isDirty) {
        onChangedOnDisk(openFile)
        return
    }
    val opened =
        viewer?.let {
            try {
                if (openFile.sourceOnly) fileViewers.openSourceOnly(it, path) else it to it.open(path)
            } catch (e: IOException) {
                warn("Cannot reopen", path, e)
                null
            }
        }
    if (opened == null) {
        editorTabs.close(openFile)
        return
    }
    val (shownBy, view) = opened
    val replacement = OpenFile(path, hosted(view), fileViewers.showsDiffs(shownBy), shownBy, openFile.sourceOnly)
    editorTabs.replace(openFile, replacement)
    showChanges(replacement)
    watch(replacement)
}
