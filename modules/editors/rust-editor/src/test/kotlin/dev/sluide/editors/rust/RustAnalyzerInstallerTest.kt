package dev.sluide.editors.rust

import dev.sluide.languageservers.ServerAvailability
import dev.sluide.languageservers.ServerCommand
import dev.sluide.localmodels.InstalledTool
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What rust-analyzer's installer adds to the shared one (`ServerToolInstallerTest` in server-tools): its names and command. */
class RustAnalyzerInstallerTest {
    @TempDir
    lateinit var dir: Path

    private val fakes by lazy { RustFakes(dir) }

    @Test
    fun `the pinned gzip install unpacks rust-analyzer into the version's folder and runs it without arguments`() {
        val installer = fakes.installer()

        installer.install(null)
        fakes.runQueued()

        val executable = fakes.root.resolve("2026-12-07/rust-analyzer").toAbsolutePath()
        assertEquals(ServerCommand(executable, emptyList()), installer.command())
        assertEquals(InstalledTool("2026-12-07", executable), installer.installed.get())
        assertEquals("rust-analyzer", installer.toolName)
        assertEquals(listOf(FAKE_ASSET), fakes.server.downloaded.map { it.path })
        // The decompressed stream is the executable itself, not the archive.
        assertTrue(executable.readText().startsWith("#!/bin/sh"), executable.readText())
    }

    @Test
    fun `the task row and a missing build name rust-analyzer`() {
        assertEquals(
            "Downloading rust-analyzer 2027-01-05 40 %",
            fakes.tool.taskName(fakes.release("2027-01-05"), 40),
        )
        assertEquals("Installing rust-analyzer 2027-01-05", fakes.tool.taskName(fakes.release("2027-01-05"), null))
        val noBuild = RustAnalyzerInstaller(fakes.settings, RustAnalyzerTool.tool(fakes.pin, null, fakes.root))
        assertEquals(
            ServerAvailability.Failed("No rust-analyzer build for this platform", canRetry = false),
            noBuild.availability.value,
        )
    }
}
