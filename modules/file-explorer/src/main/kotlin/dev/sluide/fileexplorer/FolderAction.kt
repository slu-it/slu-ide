package dev.sluide.fileexplorer

import java.nio.file.Path

/**
 * An action the window adds to the explorer's context menu, run on a folder; [perform] may throw an IOException or
 * UncheckedIOException, whose message is shown.
 *
 * Without [appliesTo] the item is always listed, disabled unless a single folder or the empty area is the target.
 * With it, the item is listed only for a single folder (the project folder for the empty area) it says yes to, and
 * is absent elsewhere, never disabled. It is asked each time the menu opens, on the FX thread: keep it cheap. It
 * only decides visibility; whether the tree changes is up to the result ([FolderActionResult.NONE]).
 */
class FolderAction(
    val label: String,
    val appliesTo: ((folder: Path) -> Boolean)? = null,
    val perform: (folder: Path) -> FolderActionResult,
)

/**
 * What a [FolderAction] did: the file to select and open (if any), and a note to show (if any). The folder is then
 * expanded and read again so that new entries show, unless the result is [none]/[NONE]: the action created nothing,
 * so the tree is left as it is (a note is still shown). [changesTree] is false only for those, never with a file.
 */
@ConsistentCopyVisibility
data class FolderActionResult private constructor(
    val open: Path?,
    val note: String?,
    val changesTree: Boolean,
) {
    companion object {
        operator fun invoke(
            open: Path?,
            note: String? = null,
        ) = FolderActionResult(open, note, changesTree = true)

        /** The action created nothing: the tree is left as it is (not expanded, not read again). */
        val NONE = none()

        /** Like [NONE], with a [note] to show. */
        fun none(note: String? = null) = FolderActionResult(null, note, changesTree = false)
    }
}
