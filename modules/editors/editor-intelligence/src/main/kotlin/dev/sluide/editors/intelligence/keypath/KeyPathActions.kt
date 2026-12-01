package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.COPY_KEY_PATH_KEYS
import dev.sluide.editors.intelligence.GO_TO_KEY_PATH_KEYS
import dev.sluide.editors.intelligence.KeyPathLookup
import dev.sluide.editors.intelligence.KeyPathPlace
import javafx.scene.Node
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent

/** What the user is told when the text changed while an action waited for its index. */
internal const val TEXT_CHANGED = "The text changed. Try again."

/**
 * The copy actions of one editor's key paths (ADR 0197): the copy key, the context menu's Copy submenu and Go to item,
 * and the status item's menu. A copy puts the text on the [clipboard] and tells "Copied <text>" through [note] at the
 * caret; while the index is stale the key and the status menu run it at once and act when it arrives.
 */
internal class KeyPathActions(
    private val editor: ExtensibleCodeEditor,
    private val keyPaths: KeyPathEditor,
    private val clipboard: (String) -> Unit,
    private val note: (offset: Int, text: String) -> Unit,
    private val showMenu: (owner: Node, items: List<MenuItem>, screenX: Double, screenY: Double) -> Unit,
    private val goTo: () -> Unit,
) {
    /**
     * The copy key: the path at the caret in the default notation, or a note why not. The caret is read now; an index
     * that arrives later answers for it, not for where the caret has moved to by then.
     */
    fun copyDefault() {
        val caret = editor.caretOffset
        if (keyPaths.runner.fresh) {
            copyDefault(keyPaths.placeAt(caret), caret)
        } else {
            keyPaths.runner.runNow { lookup -> actOn(lookup, caret) { copyDefault(it.at(caret), caret) } }
        }
    }

    /** Runs [act] with the index that arrived, or notes at [caret] that the text changed when none did. */
    private fun actOn(
        lookup: KeyPathLookup?,
        caret: Int,
        act: (KeyPathLookup) -> Unit,
    ) {
        if (lookup == null) note(caret, TEXT_CHANGED) else act(lookup)
    }

    private fun copyDefault(
        place: KeyPathPlace?,
        caret: Int,
    ) {
        when (val decision = defaultCopy(place)) {
            is DefaultCopy.Text -> copy(decision.text, caret)
            is DefaultCopy.Refused -> note(caret, decision.message)
        }
    }

    private fun copy(
        text: String,
        caret: Int,
    ) {
        clipboard(text)
        note(caret, "Copied $text")
    }

    /** The items of the editor's context menu: the Copy submenu and Go to. */
    fun menuItems(): List<MenuItem> =
        listOf(
            Menu("Copy ${keyPaths.name} Path").apply { items.setAll(copyItems(editor.caretOffset)) },
            // Shown only: the key binding takes the key.
            MenuItem("Go to ${keyPaths.name} Path…").apply {
                accelerator = GO_TO_KEY_PATH_KEYS
                setOnAction { goTo() }
            },
        )

    /** The items of the Copy submenu for the place at [caret]; the first shows the copy key. */
    private fun copyItems(caret: Int): List<MenuItem> {
        val choices = copyChoices(keyPaths.placeAt(caret), keyPaths.runner.fresh)
        return choices.mapIndexed { index, choice ->
            MenuItem(choice.label).apply {
                if (index == 0) accelerator = COPY_KEY_PATH_KEYS
                val text = choice.text
                if (text == null) isDisable = true else setOnAction { copy(text, caret) }
            }
        }
    }

    /**
     * The status item's menu at a screen point: the Copy items for the caret as of now; a stale index is run first and
     * the menu shows when it arrives.
     */
    fun statusMenu(
        screenX: Double,
        screenY: Double,
    ) {
        val owner = editor.popupOwner ?: return
        val caret = editor.caretOffset
        keyPaths.runner.runNow { lookup ->
            actOn(lookup, caret) { showMenu(owner, copyItems(caret), screenX, screenY) }
        }
    }
}

/** Puts [text] on the system clipboard. */
internal fun copyToSystemClipboard(text: String) {
    Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putString(text) })
}
