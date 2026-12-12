package dev.sluide.editors.rust

import dev.sluide.localmodels.ArchiveFormat
import dev.sluide.localmodels.Checksum
import dev.sluide.servertools.ToolPin
import java.net.URI
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** rust-analyzer's pin resource and how its releases are fetched and unpacked; the pin format is tested in server-tools. */
class RustAnalyzerToolTest {
    @Test
    fun `the pin resource names a date tag and the gzip asset of every Thoreau platform`() {
        val pin = RustAnalyzerTool.pin()

        assertEquals("2026-12-07", pin.version)
        for (platform in ToolPin.PLATFORMS) {
            val asset = checkNotNull(pin.asset(platform)) { platform }
            assertTrue(asset.name.startsWith("rust-analyzer-") && asset.name.endsWith(".gz"), asset.name)
            assertTrue(asset.bytes > 1_000_000, "${asset.bytes}")
            val sha256 = assertIs<Checksum.Sha256>(asset.checksum).hex
            assertTrue(Regex("[0-9a-f]{64}").matches(sha256), sha256)
        }
        assertEquals("rust-analyzer-aarch64-apple-darwin.gz", pin.asset("mac-aarch64")?.name)
        assertEquals("rust-analyzer-x86_64-unknown-linux-gnu.gz", pin.asset("linux-x64")?.name)
    }

    @Test
    fun `the pinned release downloads the platform's gzip from the GitHub release and unpacks it to rust-analyzer`() {
        val release = checkNotNull(RustAnalyzerTool.tool(platform = "linux-x64").pinnedRelease())

        assertEquals("2026-12-07", release.version)
        assertEquals(
            URI(
                "https://github.com/rust-lang/rust-analyzer/releases/download/2026-12-07/" +
                    "rust-analyzer-x86_64-unknown-linux-gnu.gz",
            ),
            release.url,
        )
        assertEquals(15_625_087, release.bytes)
        assertEquals(
            Checksum.Sha256("d31e5f520870877b137d24ea24bc6764d4bc901758b95d84bbd2c5292da8bb9f"),
            release.checksum,
        )
        assertEquals(ArchiveFormat.GZIP, release.format)
        assertEquals("rust-analyzer", release.executable)
    }

    @Test
    fun `the tool is named rust-analyzer, runs on stdio, and has no build for an unknown platform`() {
        val tool = RustAnalyzerTool.tool(platform = null)

        assertEquals("rust-analyzer", tool.name)
        assertEquals(emptyList(), tool.serverArguments)
        assertEquals(listOf("--version"), tool.versionArguments)
        assertEquals("rust-analyzer ", tool.versionPrefix)
        assertNull(tool.pinnedRelease())
    }

    @Test
    fun `rust-analyzer is downloaded to the tools folder of Thoreau's home`() {
        assertEquals(
            Path.of(System.getProperty("user.home"), ".sluide", "tools", "rust-analyzer"),
            RustAnalyzerTool.DEFAULT_ROOT,
        )
    }
}
