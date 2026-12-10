package dev.sluide.editors.markdown.editing

import dev.sluide.editors.markupediting.EditingKeyCombos
import dev.sluide.editors.markupediting.EditingKeys
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination

/**
 * The keys of the Markdown editing actions (ADR 0206): the shared ones ([EditingKeyCombos]), Enter and Tab; the
 * tooltips and menu items show them, the extension binds them.
 */
internal object MarkdownKeys {
    private val SHIFT = KeyCombination.SHIFT_DOWN

    val BOLD = EditingKeyCombos.BOLD
    val ITALIC = EditingKeyCombos.ITALIC
    val STRIKETHROUGH = EditingKeyCombos.STRIKETHROUGH
    val CODE = EditingKeyCombos.CODE
    val LINK = EditingKeyCombos.LINK
    val TOGGLE_TASK = EditingKeyCombos.TOGGLE_TASK
    val ENTER = KeyCodeCombination(KeyCode.ENTER)
    val TAB = KeyCodeCombination(KeyCode.TAB)
    val SHIFT_TAB = KeyCodeCombination(KeyCode.TAB, SHIFT)

    /** The key of a heading [level] (1..6), or of a paragraph with 0. */
    fun heading(level: Int) = EditingKeyCombos.heading(level)
}

/**
 * The key bindings of the Markdown editing helpers (ADR 0206): the formatting keys, the Shortcut+Alt keys (not on
 * [windows], see [EditingKeys.isBound]) and the smart Enter, Tab and Shift+Tab, each key with the action it runs.
 */
internal fun markdownKeyBindings(
    actions: MarkdownActions,
    windows: Boolean,
): List<Pair<KeyCodeCombination, () -> Boolean>> {
    val keys =
        listOf<Pair<KeyCodeCombination, () -> Boolean>>(
            MarkdownKeys.BOLD to { actions.inline(InlineStyle.BOLD) },
            MarkdownKeys.ITALIC to { actions.inline(InlineStyle.ITALIC) },
            MarkdownKeys.STRIKETHROUGH to { actions.inline(InlineStyle.STRIKETHROUGH) },
            MarkdownKeys.CODE to { actions.inline(InlineStyle.CODE) },
            MarkdownKeys.LINK to { actions.link() },
            MarkdownKeys.TOGGLE_TASK to { actions.toggleTask() },
            MarkdownKeys.ENTER to { actions.enter() },
            MarkdownKeys.TAB to { actions.tab(outdent = false) },
            MarkdownKeys.SHIFT_TAB to { actions.tab(outdent = true) },
        ) + (0..6).map { level -> MarkdownKeys.heading(level) to { actions.heading(level) } }
    return keys.filter { EditingKeys.isBound(it.first, windows) }
}
