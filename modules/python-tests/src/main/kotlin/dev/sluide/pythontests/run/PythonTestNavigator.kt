package dev.sluide.pythontests.run

import dev.sluide.pythontests.PythonRunKind
import dev.sluide.pythontests.pytestNames
import dev.sluide.pythontests.scanPython
import dev.sluide.testruns.TestId
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** As for the config files: more of a source file is not scanned. */
private const val MAX_SOURCE_BYTES = 1 shl 20

/** A place in a source file: [line] is 1-based, as `TestRuns.openFile` takes it. */
internal data class SourceLocation(
    val file: Path,
    val line: Int,
)

/**
 * From a test of a run to its source (ADR 0218), reading files: call it off the FX thread. The only place that turns
 * the 0-based lines of the scan and of pytest into the 1-based lines of the editor.
 */
internal object PythonTestNavigator {
    /**
     * Where [test] is now: a new scan of its file finds it by its names, else (a test gone, or one defined in another
     * file than the one that collects it) the line pytest reported. Without a report ([test] `null`, so the [id] says
     * no more than its suite) the suite's file from [folder], if it is there.
     */
    fun locate(
        folder: Path,
        id: TestId,
        test: ReportedTest?,
    ): SourceLocation? {
        if (test == null) return suiteFile(folder, id.suite)?.let { SourceLocation(it, 1) }
        val scanned = if (test.definedIn == test.file) scannedLine(test) else null
        return SourceLocation(test.definedIn, (scanned ?: test.line ?: 0) + 1)
    }

    private fun suiteFile(
        folder: Path,
        suite: String,
    ): Path? =
        try {
            folder.resolve(suite).normalize().takeIf(Files::isRegularFile)
        } catch (_: InvalidPathException) {
            null
        }

    private fun scannedLine(test: ReportedTest): Int? {
        val text = read(test.definedIn) ?: return null
        return scanPython(text, pytestNames(test.definedIn))
            .firstOrNull { it.kind == PythonRunKind.TEST && it.names == test.names }
            ?.nameLine
    }

    /** The text of [file] if it is a regular file within the limit: a named pipe would block. */
    private fun read(file: Path): String? {
        if (!Files.isRegularFile(file)) return null
        return try {
            val bytes = Files.newInputStream(file).use { it.readNBytes(MAX_SOURCE_BYTES + 1) }
            if (bytes.size > MAX_SOURCE_BYTES) null else String(bytes, Charsets.UTF_8)
        } catch (_: IOException) {
            null
        }
    }
}
