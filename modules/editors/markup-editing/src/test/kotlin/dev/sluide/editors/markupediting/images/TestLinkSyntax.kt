package dev.sluide.editors.markupediting.images

import dev.sluide.editors.markupediting.LinkSyntax
import dev.sluide.editors.markupediting.relativePath
import java.nio.file.Path

/**
 * A [LinkSyntax] in Markdown's shape without any escaping (`![name](path)`, `[name](path)`, `[name](path/)`), so that
 * the tests moved from markdown-editor read as they did; Markdown's escaping is its own module's test. It records
 * each call, the block flag of the images included.
 */
internal class TestLinkSyntax : LinkSyntax {
    /** Each call: the kind (`image`, `file`, `folder`), the name, the target and the folder, and for images the flag. */
    val calls = mutableListOf<String>()

    /** The block flags of the [image] calls, in order. */
    val blocks = mutableListOf<Boolean>()

    override fun image(
        name: String,
        file: Path,
        fromFolder: Path,
        block: Boolean,
    ): String {
        calls += "image $name $file $fromFolder $block"
        blocks += block
        return "![" + name + "](" + relativePath(file, fromFolder) + ")"
    }

    override fun fileLink(
        name: String,
        file: Path,
        fromFolder: Path,
    ): String {
        calls += "file $name $file $fromFolder"
        return "[" + name + "](" + relativePath(file, fromFolder) + ")"
    }

    override fun folderLink(
        name: String,
        folder: Path,
        fromFolder: Path,
    ): String {
        calls += "folder $name $folder $fromFolder"
        return "[" + name + "](" + relativePath(folder, fromFolder) + "/)"
    }
}
