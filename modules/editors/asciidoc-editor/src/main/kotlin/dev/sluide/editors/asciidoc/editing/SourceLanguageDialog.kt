package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.core.ExtensibleCodeEditor
import javafx.scene.control.TextInputDialog

/**
 * Asks for the language of a source block (Insert > Source Block…): the text entered, empty for none, or null when
 * the user cancels. The dialog belongs to the editor's window. FX thread; a seam of [AsciidocEditingExtension] that
 * the tests replace, because a real dialog blocks the FX thread.
 */
internal fun askSourceLanguage(editor: ExtensibleCodeEditor): String? =
    sourceLanguageDialog(editor).showAndWait().orElse(null)

/** The question of [askSourceLanguage], not shown yet. */
internal fun sourceLanguageDialog(editor: ExtensibleCodeEditor): TextInputDialog =
    TextInputDialog().apply {
        editor.popupOwner
            ?.scene
            ?.window
            ?.let(::initOwner)
        title = "Source Block"
        headerText = null
        contentText = "Language (empty for none):"
    }
