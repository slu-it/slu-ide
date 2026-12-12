package dev.sluide.editors.rust

import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * The empty project in the folder above rust-analyzer's working folders (ADR 0215). Started without folders,
 * rust-analyzer 0.3.3146 loaded the nearest `rust-project.json`, `.rust-project.json` or `Cargo.toml` above its
 * working folder; with this folder's `rust-project.json`, which names no crates, it loaded none of those in the folders
 * above (`~/.sluide`, the home folder), quietly, and ran no check. The crate beside it (no build script, no
 * dependencies) stopped a `Cargo.toml` above on its own, but not a `rust-project.json`; with both here, rust-analyzer
 * loads the empty project and not the crate. Measured for these three files only; a `rust-analyzer.toml` in a folder
 * above was not read (src/test/resources/rust-analyzer/README.md, "The stopper crate").
 */
internal object StopperCrate {
    const val MANIFEST =
        "[package]\nname = \"sluide-empty\"\nversion = \"0.0.0\"\nedition = \"2021\"\npublish = false\n\n" +
            "[lib]\npath = \"lib.rs\"\n\n[workspace]\n"

    /** A project without crates. */
    const val PROJECT = "{\"crates\": []}\n"

    /**
     * Makes [folder] (created) hold exactly the crate: a file with other content, a link or anything else in the place
     * of one of its files is replaced, through a temporary file moved over it in one step. Throws IOException.
     */
    fun write(folder: Path) {
        Files.createDirectories(folder)
        keep(folder.resolve("Cargo.toml"), MANIFEST.toByteArray(Charsets.UTF_8))
        keep(folder.resolve("lib.rs"), ByteArray(0))
        keep(folder.resolve("rust-project.json"), PROJECT.toByteArray(Charsets.UTF_8))
    }

    private fun keep(
        file: Path,
        content: ByteArray,
    ) {
        if (holds(file, content)) return
        // A new name each time (two windows may start at once); readable by the owner only, which is cargo's user.
        val temp = Files.createTempFile(file.parent, ".stopper-", ".tmp")
        try {
            Files.write(temp, content)
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    /** Whether [file] is a regular file (not a link) with [content]; reads at most one byte more than that. */
    private fun holds(
        file: Path,
        content: ByteArray,
    ): Boolean =
        try {
            Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) &&
                Files.newInputStream(file).use { it.readNBytes(content.size + 1) }.contentEquals(content)
        } catch (_: IOException) {
            false
        }
}
