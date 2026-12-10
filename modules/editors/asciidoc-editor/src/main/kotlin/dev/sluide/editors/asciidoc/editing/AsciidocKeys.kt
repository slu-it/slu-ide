package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.markupediting.EditingKeyCombos
import dev.sluide.editors.markupediting.EditingKeys
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination

/** The keys of the AsciiDoc editing actions (ADR 0212): the shared combinations ([EditingKeyCombos]), Enter and Tab. */
internal object AsciidocKeys {
    val BOLD = EditingKeyCombos.BOLD
    val ITALIC = EditingKeyCombos.ITALIC
    val STRIKETHROUGH = EditingKeyCombos.STRIKETHROUGH
    val MONOSPACE = EditingKeyCombos.CODE
    val LINK = EditingKeyCombos.LINK
    val TOGGLE_CHECKLIST = EditingKeyCombos.TOGGLE_TASK
    val ENTER = KeyCodeCombination(KeyCode.ENTER)
    val TAB = KeyCodeCombination(KeyCode.TAB)
    val SHIFT_TAB = KeyCodeCombination(KeyCode.TAB, KeyCombination.SHIFT_DOWN)

    /** The key of a section level (1..5), or of a paragraph with 0. */
    fun section(level: Int) = EditingKeyCombos.heading(level)
}

/**
 * The key bindings of the AsciiDoc editing helpers (ADR 0212): the formatting keys, the Shortcut+Alt keys (not on
 * [windows], see [EditingKeys.isBound]) and, only while a hook of [parts] is set, Enter, Tab and Shift+Tab; each key
 * with the action it runs. Section levels 1 to 5 and the paragraph have keys; the document title has none.
 */
internal fun asciidocKeyBindings(
    actions: AsciidocActions,
    parts: AsciidocEditingParts,
    windows: Boolean,
): List<Pair<KeyCodeCombination, () -> Boolean>> {
    val formatting =
        listOf<Pair<KeyCodeCombination, () -> Boolean>>(
            AsciidocKeys.BOLD to { actions.inline(InlineStyle.BOLD) },
            AsciidocKeys.ITALIC to { actions.inline(InlineStyle.ITALIC) },
            AsciidocKeys.STRIKETHROUGH to { actions.inline(InlineStyle.STRIKETHROUGH) },
            AsciidocKeys.MONOSPACE to { actions.inline(InlineStyle.MONOSPACE) },
            AsciidocKeys.LINK to { actions.link() },
            AsciidocKeys.TOGGLE_CHECKLIST to { actions.toggleChecklist() },
        ) + (0..5).map { level -> AsciidocKeys.section(level) to { actions.sectionLevel(level) } }
    val lists =
        if (parts.tableKeys == null && parts.listKeys == null) {
            emptyList()
        } else {
            listOf<Pair<KeyCodeCombination, () -> Boolean>>(
                AsciidocKeys.ENTER to { actions.enter() },
                AsciidocKeys.TAB to { actions.tab(outdent = false) },
                AsciidocKeys.SHIFT_TAB to { actions.tab(outdent = true) },
            )
        }
    return (formatting + lists).filter { EditingKeys.isBound(it.first, windows) }
}
