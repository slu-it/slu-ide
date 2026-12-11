package dev.sluide.editors.core.code

import dev.sluide.textediting.DiskChange
import dev.sluide.textediting.LineEnding
import java.nio.file.NoSuchFileException

internal fun CodeView.reloadFromDisk() {
    val read =
        try {
            decodeContent(content.read())
        } catch (_: NoSuchFileException) {
            hideConflict()
            if (!deletedShown) banners.children += deletedBanner
            return
        }
    banners.children -= deletedBanner
    when (DiskChange.decide(read.raw, savedText, area.text, dirty.get())) {
        DiskChange.IGNORE -> {
            // Kept mine: the next save writes the view's text in the view's encoding over the file.
            format.unchanged(read.raw, read.encoding, !keptMine.get())
            if (!keptMine.get()) content.adopted()
            showEncoding()
            hideConflict()
        }

        DiskChange.RELOAD -> {
            load(read)
        }

        DiskChange.CONFLICT -> {
            conflict = read
            if (!conflictShown) banners.children += conflictBanner
        }
    }
}

/**
 * Shows [read] as the saved text, keeping caret, scroll position and undo history. [read] is always the content's
 * last read (a reload, or the conflict's, which every later reload replaces or hides), so the content is told.
 */
internal fun CodeView.load(read: DecodedContent) {
    val text = LineEnding.normalize(read.raw)
    hideConflict()
    format.read(read.raw, read.encoding)
    showReadOnly(!read.valid)
    showEncoding()
    // The reload is an undo step of its own.
    replaceMinimally(text)
    savedText = text
    keptMine.set(false)
    undoManager.mark()
    undoManager.preventMerge()
    content.adopted()
}

/** Keeps the unsaved text over the file's new one, which only counts as saved, so the next save overwrites it. */
internal fun CodeView.keepMine() {
    conflict?.let { savedText = LineEnding.normalize(it.raw) }
    keptMine.set(true)
    hideConflict()
}

internal fun CodeView.hideConflict() {
    conflict = null
    banners.children -= conflictBanner
}
