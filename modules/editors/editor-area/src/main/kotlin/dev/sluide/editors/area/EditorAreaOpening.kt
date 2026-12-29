package dev.sluide.editors.area

import dev.sluide.editors.core.FileView
import java.io.IOException
import java.nio.file.Path

/**
 * Opens a new tab for [path], which is not open, with the first viewer that can show it, selected if [select];
 * `null` if no viewer can show or read it, or [accept] rejects its view, which is then disposed. With [right] the tab
 * opens on that side as [EditorArea.openOnSide] does, and [select] does not count.
 */
internal fun EditorArea.openTab(
    path: Path,
    select: Boolean,
    right: Boolean? = null,
    accept: (FileView) -> Boolean = { true },
): OpenFile? {
    val viewer = fileViewers.viewerFor(path) ?: return null
    val view =
        try {
            viewer.open(path)
        } catch (e: IOException) {
            warn("Cannot open", path, e)
            return null
        }
    if (!accept(view)) return null.also { view.dispose() }
    val showsDiffs = fileViewers.showsDiffs(viewer)
    val openFile =
        if (right == null) {
            editorTabs.open(path, hosted(view), showsDiffs, viewer, select)
        } else {
            OpenFile(path, hosted(view), showsDiffs, viewer).also { openOnSide(it, right) }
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
    val view =
        viewer?.let {
            try {
                hosted(it.open(path))
            } catch (e: IOException) {
                warn("Cannot reopen", path, e)
                null
            }
        }
    if (viewer == null || view == null) {
        editorTabs.close(openFile)
        return
    }
    val replacement = OpenFile(path, view, fileViewers.showsDiffs(viewer), viewer)
    editorTabs.replace(openFile, replacement)
    showChanges(replacement)
    watch(replacement)
}
