package dev.sluide.editors.rust

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

private const val MAX_MANIFEST_BYTES = 64 * 1024
private val TABLE_HEADER = Regex("""^\s*\[\[?\s*([^\[\]]*?)\s*]]?\s*(#.*)?$""")
private val NAME = Regex("""^\s*name\s*=\s*(?:"([^"]*)"|'([^']*)')\s*(#.*)?$""")

/**
 * The name the status line gives the Cargo workspace or package in [root]: the `name` of the `[package]` table in its
 * `Cargo.toml`, else (a virtual workspace, no name, a manifest that cannot be read) the folder's own name. Reads at
 * most the first 64 KiB of a regular file, for the FX thread; control characters are dropped.
 */
internal fun cargoName(root: Path): String =
    packageName(root.resolve("Cargo.toml")) ?: root.fileName?.toString() ?: root.toString()

private fun packageName(manifest: Path): String? {
    if (!Files.isRegularFile(manifest)) return null
    val text =
        try {
            Files.newInputStream(manifest).use { it.readNBytes(MAX_MANIFEST_BYTES) }.toString(Charsets.UTF_8)
        } catch (_: IOException) {
            return null
        }
    var table: String? = null
    for (line in text.lineSequence()) {
        val header = TABLE_HEADER.matchEntire(line)
        if (header != null) {
            table = header.groupValues[1]
            continue
        }
        if (table != "package") continue
        val name = NAME.matchEntire(line) ?: continue
        return name.groupValues[1]
            .ifEmpty { name.groupValues[2] }
            .filterNot { it.isISOControl() }
            .ifEmpty { null }
    }
    return null
}
