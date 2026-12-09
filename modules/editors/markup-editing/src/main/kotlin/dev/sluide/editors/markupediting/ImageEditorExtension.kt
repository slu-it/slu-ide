package dev.sluide.editors.markupediting

import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.ExtensibleCodeEditor
import java.nio.file.Path

/**
 * The paste handler for clipboard images and the file drop handler of a markup format's sources (ADR 0206, 0211), for
 * the files [appliesTo] takes, with the links [syntax] writes; the toolbar and menu entries are the format's, calling
 * [ImageSupport.insertImage] and [ImageSupport.insertItems]. The handle removes both handlers.
 */
class ImageEditorExtension(
    private val images: ImageSupport,
    private val appliesTo: (Path) -> Boolean,
    private val syntax: LinkSyntax,
) : CodeEditorExtension {
    override fun extend(editor: ExtensibleCodeEditor): AutoCloseable? =
        if (appliesTo(editor.file.value)) images.attach(editor, syntax) else null
}
