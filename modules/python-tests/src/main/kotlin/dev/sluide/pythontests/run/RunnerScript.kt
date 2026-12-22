package dev.sluide.pythontests.run

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import java.util.HexFormat

private const val RUNNER = "runner.py"

/**
 * `runner.py`, the script a Python test run starts (ADR 0218), written to disk for the python to read:
 * `<cacheRoot>/<hash of its content>/runner.py`, so another version of Thoreau writes its own and old ones stay.
 */
internal class RunnerScript(
    private val cacheRoot: Path = Path.of(System.getProperty("user.home"), ".sluide", "cache", "pytest-runner"),
) {
    /**
     * The script, written first when it is missing or holds something else: through a temp file and an atomic move, as
     * two windows may do it at once, and readable by the user only. Reads and writes files: off the JavaFX thread.
     * Throws [IOException].
     */
    fun file(): Path {
        val content =
            checkNotNull(RunnerScript::class.java.getResourceAsStream(RUNNER)) { "no $RUNNER" }.use { it.readBytes() }
        val folder = cacheRoot.resolve(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)))
        val file = folder.resolve(RUNNER)
        if (Files.isRegularFile(file) && Files.readAllBytes(file).contentEquals(content)) return file
        Files.createDirectories(folder)
        // A temp file is readable and writable by its owner only, and the move keeps that.
        val temporary = Files.createTempFile(folder, "runner", ".tmp")
        try {
            Files.write(temporary, content)
            Files.move(temporary, file, ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(temporary)
        }
        return file
    }
}
