package dev.sluide.editors.area

import java.io.IOException

internal fun EditorArea.watch(openFile: OpenFile) {
    val path = openFile.path
    watches.remove(openFile)?.close()
    watches[openFile] =
        fileWatcher.watch(path.parent) { changed ->
            // The folder itself is reported when events were lost or it was deleted: check the file anyway.
            if (path in changed || path.parent in changed) onChangedOnDisk(openFile)
        }
}

internal fun EditorArea.onChangedOnDisk(openFile: OpenFile) {
    if (openFile !in editorTabs.tabs) return
    if (fileViewers.viewerFor(openFile.path) == null && !openFile.isDirty) {
        // Deleted, renamed away, or not viewable anymore. With unsaved changes, the tab stays and its view tells.
        editorTabs.close(openFile)
        return
    }
    // Renew the watch: the folder may have been deleted and recreated, which ends the old one. Before the reload: a
    // change in between is read or reported, not lost with the old watch.
    watch(openFile)
    updateView(openFile)
}

/** Shows the file's current content and marks its changes. */
internal fun EditorArea.updateView(openFile: OpenFile) {
    try {
        openFile.editor.reload()
    } catch (e: IOException) {
        // Keep showing the last content; the next change will try again.
        warn("Cannot reload", openFile.path, e)
        return
    }
    showChanges(openFile)
}
