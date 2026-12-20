package dev.sluide.rusttests

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

internal class WindowFormTest {
    @TempDir
    lateinit var tmp: Path

    private val base: Path get() = tmp.toRealPath()

    @Test
    fun `a path below the real root moves below the window's root, normalized`() {
        val form = WindowForm(Path.of("/win/p"), Path.of("/real/p"))

        assertEquals(Path.of("/win/p/src/a.rs"), form.of(Path.of("/real/p/src/a.rs")))
        assertEquals(Path.of("/win/p/src/a.rs"), form.of(Path.of("/real/p/x/../src/a.rs")))
        assertEquals(Path.of("/win/p"), form.of(Path.of("/real/p")))
    }

    @Test
    fun `a path outside the real root stays as it is, and a sibling with the same prefix is outside`() {
        val form = WindowForm(Path.of("/win/p"), Path.of("/real/p"))

        assertEquals(Path.of("/elsewhere/a.rs"), form.of(Path.of("/elsewhere/a.rs")))
        assertEquals(Path.of("/real/p2/a.rs"), form.of(Path.of("/real/p2/a.rs")))
    }

    @Test
    fun `the root of a runnable is found in the editor's file, whichever form rust-analyzer gave it`() {
        val real = Files.createDirectories(base.resolve("real/p"))
        Files.createDirectories(real.resolve("src"))
        Files.writeString(real.resolve("src/a.rs"), "")
        val link = Files.createSymbolicLink(base.resolve("link"), real)
        val file = link.resolve("src/a.rs")

        assertEquals(link.resolve("x"), WindowForm.forRunnable(real, file).of(real.resolve("x")))
        assertEquals(link.resolve("x"), WindowForm.forRunnable(link, file).of(real.resolve("x")))
    }

    @Test
    fun `a link inside the project that changes the tail still finds the root among the file's folders`() {
        val real = Files.createDirectories(base.resolve("real/p"))
        Files.createDirectories(real.resolve("deep/src"))
        Files.writeString(real.resolve("deep/src/a.rs"), "")
        Files.createSymbolicLink(real.resolve("alias"), real.resolve("deep/src"))
        val link = Files.createSymbolicLink(base.resolve("link"), real)
        val file = link.resolve("alias/a.rs")

        assertEquals(link, WindowForm.forRunnable(real, file).window)
        assertEquals(link.resolve("x"), WindowForm.forRunnable(real, file).of(real.resolve("x")))
    }

    @Test
    fun `a folder of the file with the same tail but another real path is not the root`() {
        val other = Files.createDirectories(base.resolve("r/q/src"))
        Files.writeString(other.resolve("a.rs"), "")
        val project = Files.createDirectories(base.resolve("w/p"))
        Files.createSymbolicLink(project.resolve("src"), other)
        val root = base.resolve("r/q")

        val form = WindowForm.forRunnable(root, project.resolve("src/a.rs"))

        assertEquals(root, form.window)
    }

    @Test
    fun `a root that is no folder of the file is taken as given`() {
        val real = Files.createDirectories(base.resolve("real/p"))
        val elsewhere = Files.createDirectories(base.resolve("elsewhere"))

        assertEquals(elsewhere, WindowForm.forRunnable(elsewhere, real.resolve("src/a.rs")).window)
    }

    @Test
    fun `a file that is gone is found by its closest existing folder`() {
        val real = Files.createDirectories(base.resolve("real/p"))
        val link = Files.createSymbolicLink(base.resolve("link"), real)

        assertEquals(link, WindowForm.forRunnable(real, link.resolve("src/gone.rs")).of(real))
    }

    @Test
    fun `realOf resolves the links of the part that exists and appends the rest`() {
        val real = Files.createDirectories(base.resolve("real/p"))
        val link = Files.createSymbolicLink(base.resolve("link"), real)

        assertEquals(real.resolve("b"), WindowForm.realOf(link.resolve("x/../b")))
        assertEquals(real.resolve("src/gone.rs"), WindowForm.realOf(link.resolve("src/gone.rs")))
    }
}
