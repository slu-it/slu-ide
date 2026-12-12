package dev.sluide.editors.rust

import dev.sluide.localmodels.Checksum
import dev.sluide.localmodels.ToolRelease
import dev.sluide.servertools.ServerToolFakes
import dev.sluide.servertools.ToolAsset
import dev.sluide.servertools.ToolPin
import dev.sluide.settings.SettingsStore
import java.nio.file.Path

/** The asset of the fake pin, on the fake platform `linux-aarch64`. */
internal const val FAKE_ASSET = "rust-analyzer-aarch64-unknown-linux-gnu.gz"

/**
 * A [RustAnalyzerInstaller] over a real [dev.sluide.localmodels.ToolInstaller] in [dir] ([ServerToolFakes]: the downloads
 * write a gzip holding a shell script as rust-analyzer, the work runs when the test calls [runQueued]), with a pin of
 * 2026-12-07.
 */
internal class RustFakes(
    dir: Path,
) {
    val pin =
        ToolPin(
            "2026-12-07",
            mapOf(
                "linux-aarch64" to
                    ToolAsset(
                        FAKE_ASSET,
                        RustAnalyzerTool.downloadUrl("2026-12-07", "linux-aarch64", FAKE_ASSET),
                        15_209_513,
                        Checksum.Sha256("a".repeat(64)),
                    ),
            ),
        )
    val tool = RustAnalyzerTool.tool(pin, "linux-aarch64", dir.resolve("tools/rust-analyzer"))
    val root: Path get() = tool.root
    val store by lazy { SettingsStore(dir.resolve("settings.properties")) }
    val settings by lazy { RustSettings(store) }
    val server = ServerToolFakes(tool)

    fun installer() = RustAnalyzerInstaller(settings, tool, server.tools())

    fun release(version: String): ToolRelease = server.release(version)

    fun runQueued() = server.runQueued()
}
