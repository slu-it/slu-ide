package dev.sluide.rustcommon

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.createDirectories
import kotlin.io.path.setPosixFilePermissions
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The fake executables are POSIX files with the executable bit, as on Linux and macOS (CI runs both).
class UsableCargoTest {
    @TempDir
    lateinit var dir: Path

    private fun file(
        name: String,
        permissions: String,
    ): Path =
        dir.resolve(name).also {
            it.parent.createDirectories()
            it.writeText("#!/bin/sh\n")
            it.setPosixFilePermissions(PosixFilePermissions.fromString(permissions))
        }

    @Test
    fun `an absolute executable file is the cargo`() {
        val cargo = file("bin/cargo", "rwxr-xr-x")

        assertEquals(cargo, usableCargo(cargo.toString()))
    }

    @Test
    fun `no path, a missing file, a file without the executable bit, a folder and a relative path are none`() {
        val plain = file("plain/cargo", "rw-r--r--")
        file("rel/cargo", "rwxr-xr-x")

        assertNull(usableCargo(null))
        assertNull(usableCargo(""))
        assertNull(usableCargo(dir.resolve("missing/cargo").toString()))
        assertNull(usableCargo(plain.toString()))
        assertNull(usableCargo(dir.toString()))
        assertNull(usableCargo("rel/cargo"))
        assertNull(usableCargo("cargo"))
    }

    @Test
    fun `a relative path to an executable file is none, however it resolves from the working folder`() {
        val cargo = file("bin/cargo", "rwxr-xr-x")
        val relative = Path.of("").toAbsolutePath().relativize(cargo)
        assertTrue(Files.isExecutable(relative), "the relative path reaches the file")

        assertNull(usableCargo(relative.toString()))
    }

    @Test
    fun `text that is no path is none`() {
        assertNull(usableCargo("/bin/ca\u0000rgo"))
    }
}
