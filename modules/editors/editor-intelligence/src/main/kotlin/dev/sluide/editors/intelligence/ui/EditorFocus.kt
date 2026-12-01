package dev.sluide.editors.intelligence.ui

import dev.sluide.editors.core.ExtensibleCodeEditor

/** Whether [editor]'s text area is the focus owner of its scene; for the Navigate menu's actions on the focused editor. */
internal fun hasFocus(editor: ExtensibleCodeEditor): Boolean {
    val area = editor.popupOwner ?: return false
    return area.scene?.focusOwner === area
}
