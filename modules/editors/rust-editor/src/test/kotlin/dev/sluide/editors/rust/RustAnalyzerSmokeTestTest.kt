package dev.sluide.editors.rust

import dev.sluide.localmodels.ToolInstaller
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * rust-analyzer's smoke test: `rust-analyzer --version` and one `initialize` on its standard input against a shell
 * script that plays rust-analyzer (Linux and macOS), and the real one if there is one; the smoke test's rules are in
 * `LspSmokeTestTest` (server-tools).
 */
class RustAnalyzerSmokeTestTest {
    @TempDir
    lateinit var dir: Path

    private val smokeTest = RustAnalyzerTool.tool(platform = "linux-aarch64").smokeTest()

    /**
     * Plays rust-analyzer: the version line, and an `initialize` answer alone. Measured with the pinned 2026-12-07
     * build and the smoke test's exact `initialize` in an empty folder without cargo: it sent exactly one message, the
     * `id` 1 result, and nothing before or after for 4 s ("Failed to load workspaces." and
     * `window/workDoneProgress/create` come only after `initialized` or `didOpen`).
     */
    private fun fakeAnalyzer(version: String): Path {
        assumeTrue(!System.getProperty("os.name").startsWith("Windows"), "the fake is a shell script")
        val answer = """{"jsonrpc":"2.0","id":1,"result":{"capabilities":{}}}"""
        val script = dir.resolve("rust-analyzer")
        script.writeText(
            """
            |#!/bin/sh
            |case "${'$'}*" in
            |  --version) $version ;;
            |  *) body='$answer'; printf 'Content-Length: %s\r\n\r\n%s' "${'$'}{#body}" "${'$'}body" ;;
            |esac
            |
            """.trimMargin(),
        )
        Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"))
        return script
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "echo 'rust-analyzer 0.3.3146-standalone'|",
            "echo 'rustc 1.80.0'|`rust-analyzer --version` printed \"rustc 1.80.0\", not a rust-analyzer version",
        ],
    )
    fun `rust-analyzer is checked with --version, which must print rust-analyzer, and one initialize`(
        version: String,
        reason: String?,
    ) {
        assertEquals(reason, smokeTest.check(fakeAnalyzer(version)))
    }

    /**
     * The real rust-analyzer: the one in `SLUIDE_TEST_RUST_ANALYZER`, else the one Thoreau installed under
     * `~/.sluide/tools/rust-analyzer`; skipped without either.
     */
    @Test
    fun `the real rust-analyzer passes`() {
        val analyzer =
            System.getenv("SLUIDE_TEST_RUST_ANALYZER")?.let(Path::of)
                ?: ToolInstaller(
                    RustAnalyzerTool.DEFAULT_ROOT,
                    { null },
                    { _, _ -> "" },
                ).use { it.current.get()?.executable }
        assumeTrue(analyzer != null && Files.isExecutable(analyzer), "no rust-analyzer installed")

        assertNull(smokeTest.check(checkNotNull(analyzer)))
    }
}
