package dev.sluide.editors.markdown.editing.images

import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.markdown.editing.isMarkdownSource

/**
 * The paste handler for clipboard images and the file drop handler of Markdown sources (ADR 0206), for files named
 * `.md`, `.markdown` or `.mdx`; the toolbar and menu entries are [dev.sluide.editors.markdown.editing.MarkdownEditingParts]'.
 * The handle removes both handlers.
 */
internal class ImageEditorExtension(
    private val images: ImageSupport,
) : CodeEditorExtension {
    override fun extend(editor: ExtensibleCodeEditor): AutoCloseable? =
        if (isMarkdownSource(editor.file.value.toString())) images.attach(editor) else null
}
