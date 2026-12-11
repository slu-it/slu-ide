package dev.sluide.editors.area

import dev.sluide.editors.core.EditableFileView
import java.io.IOException

/**
 * Whether to close [tabs] from the UI: files with unsaved changes are saved or discarded as [confirmSave] says,
 * then tabs that still run something are confirmed ([confirmClose]). Nothing closes when either is cancelled or
 * saving fails.
 */
internal fun EditorArea.confirmClosing(tabs: List<EditorTab>): Boolean {
    if (!saveBeforeClosing(tabs)) return false
    val warnings = tabs.mapNotNull { it.closeWarning }
    return warnings.isEmpty() || confirmClose(warnings)
}

/** Saves or discards the unsaved changes of the files among [tabs] as [confirmSave] says; `false` to close none. */
internal fun EditorArea.saveBeforeClosing(tabs: List<EditorTab>): Boolean {
    val dirty = tabs.filterIsInstance<OpenFile>().filter { it.isDirty }
    if (dirty.isEmpty()) return true
    return when (confirmSave(dirty.map { shownPath(it.path, projectFolder()) })) {
        SaveChoice.SAVE -> dirty.map(::save).all { it }
        SaveChoice.DISCARD -> true
        SaveChoice.CANCEL -> false
    }
}

internal fun EditorArea.save(openFile: OpenFile): Boolean {
    if (!openFile.isDirty) return true
    val view = openFile.editor as? EditableFileView ?: return true
    return try {
        view.save()
        onFileSaved(openFile.path)
        true
    } catch (e: IOException) {
        showError("${openFile.name} could not be saved. ${saveFailureReason(e)}")
        false
    }
}
