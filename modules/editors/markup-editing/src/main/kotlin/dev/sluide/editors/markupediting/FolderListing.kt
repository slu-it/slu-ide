package dev.sluide.editors.markupediting

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/** At most this many entries of a folder are offered. */
const val MAX_PATH_ITEMS = 500

/** An entry of a listed folder: its file [name] and whether it is a folder. */
data class FolderEntry(
    val name: String,
    val directory: Boolean,
)

/**
 * The entries of [folder] whose name starts with [prefix] (ignoring case), hidden ones (a leading dot) and names with a
 * line break left out, as well as those [accept] refuses; folders first, then by name ignoring case (then exact), at
 * most [MAX_PATH_ITEMS]. Empty when the folder is missing or unreadable. Reads names only; call it off the FX thread
 * (ADR 0211).
 */
fun listFolder(
    folder: Path,
    prefix: String,
    accept: (name: String) -> Boolean = { true },
): List<FolderEntry> {
    val entries =
        try {
            Files.newDirectoryStream(folder).use { stream ->
                stream.map { FolderEntry(it.fileName.toString(), Files.isDirectory(it)) }
            }
        } catch (_: IOException) {
            return emptyList()
        }
    return entries
        .filter { !it.name.startsWith(".") && it.name.none { c -> c == '\n' || c == '\r' } }
        .filter { it.name.startsWith(prefix, ignoreCase = true) }
        .filter { accept(it.name) }
        .sortedWith(compareBy<FolderEntry>({ !it.directory }, { it.name.lowercase() }, { it.name }))
        .take(MAX_PATH_ITEMS)
}
