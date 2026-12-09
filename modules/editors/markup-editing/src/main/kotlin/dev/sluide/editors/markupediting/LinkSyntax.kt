package dev.sluide.editors.markupediting

import java.nio.file.Path

/**
 * How a markup format writes the links that the image features insert (ADR 0211): Insert Image…, Paste Image and file
 * drops. Each call gets the label to show ([name]), the target (absolute, normalized) and [fromFolder], the folder of
 * the document (absolute, normalized), so that the format writes the path its own way: relative with `/`
 * ([relativePath]) and escaped as its renderer resolves it. No file system access.
 */
interface LinkSyntax {
    /**
     * The text for an image [file], [name] being the file name without its last extension. [block]: the image sits on
     * a line of its own (nothing but whitespace beside the inserted text), which a format may write as a block image.
     */
    fun image(
        name: String,
        file: Path,
        fromFolder: Path,
        block: Boolean,
    ): String

    /** The link to any other [file], [name] being its file name. */
    fun fileLink(
        name: String,
        file: Path,
        fromFolder: Path,
    ): String

    /** The link to a [folder], [name] being its name (empty for a file system root). */
    fun folderLink(
        name: String,
        folder: Path,
        fromFolder: Path,
    ): String
}
