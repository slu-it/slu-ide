package dev.sluide.rusttests

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class CargoProgramTest {
    @TempDir
    lateinit var tmp: Path

    @Test
    fun `an absolute executable file is the cargo to run, anything else is the login shell's`() {
        val cargo = Files.createFile(tmp.resolve("cargo"))
        cargo.toFile().setExecutable(true)
        val plain = Files.createFile(tmp.resolve("plain"))
        plain.toFile().setExecutable(false)

        assertEquals(cargo.toString(), programOf(cargo.toString()))
        assertNull(programOf(plain.toString()))
        assertNull(programOf("cargo"))
        assertNull(programOf(tmp.resolve("missing").toString()))
        assertNull(programOf(null))
    }
}
