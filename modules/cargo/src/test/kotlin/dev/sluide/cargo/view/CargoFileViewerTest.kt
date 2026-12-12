package dev.sluide.cargo.view

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.DefaultTextFileViewer
import dev.sluide.editors.core.FileViewers
import dev.sluide.editors.core.TomlSampleViewer
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CargoFileViewerTest {
    @TempDir
    lateinit var dir: Path

    private val cargo = CargoFileViewer()
    private val toml = TomlSampleViewer()
    private val viewers = FileViewers(listOf(toml, cargo), DefaultTextFileViewer())

    private fun file(name: String) = dir.resolve(name).apply { parent.createDirectories() }.apply { writeText("") }

    @Test
    fun `Cargo toml opens in the Cargo viewer by its exact name, Cargo lock and other TOML files do not`() {
        assertSame(cargo, viewers.viewerFor(file("Cargo.toml")))
        // The only name cargo reads.
        assertSame(toml, viewers.viewerFor(file("crates/x/cargo.toml")))
        assertSame(toml, viewers.viewerFor(file("Cargo.lock")))
        assertSame(toml, viewers.viewerFor(file("pyproject.toml")))
        assertSame(toml, viewers.viewerFor(file("Cargo.toml.toml")))
        assertFalse(cargo.canOpen(file("Cargo.lock")))
        assertFalse(cargo.canOpen(dir.root), "no file name")
        assertTrue(viewers.showsDiffs(cargo))
        assertSame(CoreHighlighters.toml, cargo.sourceHighlighter)
    }

    @Test
    fun `a binary or missing Cargo toml is not opened`() {
        val binary = dir.resolve("Cargo.toml").apply { writeBytes(byteArrayOf(0, 1, 2)) }

        assertFalse(cargo.canOpen(binary))
        assertFalse(cargo.canOpen(dir.resolve("missing/Cargo.toml")))
    }
}
