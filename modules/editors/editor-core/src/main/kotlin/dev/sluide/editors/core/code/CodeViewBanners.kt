package dev.sluide.editors.core.code

import javafx.scene.layout.HBox

internal fun CodeView.showReadOnly(readOnly: Boolean) {
    showBanner(invalidBanner, readOnly)
    showEditable()
}

/** The text is editable unless shown [readOnly] or locked by an extension. */
internal fun CodeView.showEditable() {
    area.isEditable = !readOnly && !additions.locks.held
}

/** Converts the file to UTF-8, as the encoding banner's button and the status line's menu do. */
internal fun CodeView.convertEncoding() {
    format.convertEncoding()
    showEncoding()
    area.requestFocus()
}

internal fun CodeView.showEncoding() {
    showBanner(encodingBanner, format.encodingConvertible)
}

/** Shows [banner] below the others if [shown], else hides it. */
internal fun CodeView.showBanner(
    banner: HBox,
    shown: Boolean,
) {
    if (!shown) {
        banners.children -= banner
    } else if (banner !in banners.children) {
        banners.children += banner
    }
}
