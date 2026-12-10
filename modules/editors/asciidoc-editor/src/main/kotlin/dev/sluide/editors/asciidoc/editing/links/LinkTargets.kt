package dev.sluide.editors.asciidoc.editing.links

import java.io.IOException
import java.net.URLDecoder
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** A scheme of two or more letters (`https:`, `file:`), so a Windows drive letter is no URL. */
internal val URL_SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]+:")

/** The extensions of AsciiDoc files, whose ids a cross reference can name. */
private val ASCIIDOC_EXTENSIONS = setOf("adoc", "asciidoc", "asc", "ad")

/** Whether [name] is the name of an AsciiDoc file. */
internal fun isAsciidocName(name: String?): Boolean =
    name != null && name.substringAfterLast('.', "") in ASCIIDOC_EXTENSIONS

/** The longest AsciiDoc file whose ids are read for `xref:file#` completion and the anchor check: 1 MiB. */
internal const val MAX_ANCHOR_FILE_BYTES = 1024 * 1024

/**
 * The root the preview converts [file] under, given the [projectFolder] (absolute, normalized) the view belongs to:
 * the project folder when the file lies in it, else the file's folder (the rule of `Preview.root`; a file without a
 * folder, the file system root, is its own, where `Preview.root` has no answer: this keeps the function total).
 */
internal fun previewRoot(
    file: Path,
    projectFolder: Path?,
): Path = projectFolder?.takeIf { file.startsWith(it) } ?: file.parent ?: file

/** The target as the preview reads it: its percent-escapes undone; as written while it is no valid escape. */
internal fun decodedTarget(written: String): String =
    try {
        URLDecoder.decode(written.replace("+", "%2B"), Charsets.UTF_8)
    } catch (_: IllegalArgumentException) {
        written
    }

/** [relative] resolved against [base] (an absolute one stays), or null for a path the file system refuses. */
internal fun resolveTarget(
    base: Path,
    relative: String,
): Path? =
    try {
        base.resolve(relative).normalize()
    } catch (_: InvalidPathException) {
        null
    }

/**
 * The real path of [path] when it exists and lies inside the real path of [root], else null: what an include or the
 * read of another file may use, as `RootIncludes` decides it (a link out of the root does not count).
 */
internal fun realInside(
    path: Path,
    root: Path,
): Path? =
    try {
        val realRoot = root.toRealPath()
        path.toRealPath().takeIf { it.startsWith(realRoot) }
    } catch (_: IOException) {
        null
    }
