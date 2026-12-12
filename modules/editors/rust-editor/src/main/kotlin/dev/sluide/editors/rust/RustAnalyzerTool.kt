package dev.sluide.editors.rust

import dev.sluide.localmodels.ArchiveFormat
import dev.sluide.servertools.ServerTool
import dev.sluide.servertools.ToolPin
import java.net.URI
import java.nio.file.Path

/** The release assets of rust-lang/rust-analyzer: `<DOWNLOADS><tag>/<asset>` on github.com. */
private const val DOWNLOADS = "https://github.com/rust-lang/rust-analyzer/releases/download/"

/**
 * rust-analyzer as a server tool (ADR 0159): downloaded to `~/.sluide/tools/rust-analyzer` from its GitHub release,
 * pinned in `rust-analyzer-release.properties` (the release's date tag, and per platform the asset, its size and
 * SHA-256), run without arguments (language server on standard input and output), checked with
 * `rust-analyzer --version` printing `rust-analyzer …`. An asset is one gzip stream holding the executable. The
 * installed version is the release's tag (`2026-12-07`); the version command's output is only checked for its prefix,
 * and date tags order as versions do.
 */
internal object RustAnalyzerTool {
    val DEFAULT_ROOT: Path = Path.of(System.getProperty("user.home"), ".sluide", "tools", "rust-analyzer")

    /** The pin of the module's resource; a missing or broken one is a build error. */
    fun pin(): ToolPin = ToolPin.load(RustAnalyzerTool::class.java, "rust-analyzer-release.properties", ::downloadUrl)

    /** Where [asset] of [version] is downloaded from: the GitHub release, the same for every platform. */
    fun downloadUrl(
        version: String,
        platform: String,
        asset: String,
    ) = URI("$DOWNLOADS$version/$asset")

    fun tool(
        pin: ToolPin = pin(),
        platform: String? = ToolPin.currentPlatform(),
        root: Path = DEFAULT_ROOT,
    ) = ServerTool(
        name = "rust-analyzer",
        root = root,
        pin = pin,
        platform = platform,
        format = ArchiveFormat.GZIP,
        // The gzip of an asset holds the executable only.
        executableIn = { "rust-analyzer" },
        serverArguments = emptyList(),
        versionArguments = listOf("--version"),
        versionPrefix = "rust-analyzer ",
    )
}
