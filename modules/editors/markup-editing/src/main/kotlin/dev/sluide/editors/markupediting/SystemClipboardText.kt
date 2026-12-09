package dev.sluide.editors.markupediting

import javafx.scene.input.Clipboard

/** The plain text of the system clipboard, null when it holds none; on the FX thread. */
fun systemClipboardText(): String? = Clipboard.getSystemClipboard().string
