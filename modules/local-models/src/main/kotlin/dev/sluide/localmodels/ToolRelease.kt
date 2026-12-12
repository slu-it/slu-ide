package dev.sluide.localmodels

import java.io.IOException
import java.net.URI
import java.nio.file.Path

/** How the file of a [ToolRelease] holds its tool. */
enum class ArchiveFormat {
    /** A gzip-compressed tar archive (`.tar.gz`, `.tgz`). */
    TAR_GZ,

    /** A zip archive. */
    ZIP,

    /** The file is the executable itself. */
    PLAIN,

    /** The file is one gzip stream (not a tar) that decompresses to the executable (`rust-analyzer-….gz`). */
    GZIP,
}

/**
 * One release of a command-line tool, for one platform: its [version] (also the name of its folder, so letters,
 * digits and `.`, `_`, `+`, `-` only), where its file comes from, the file's size and [checksum] (from a pin or the
 * release's published digest), its [format], and the [executable]'s path inside the archive (`/`-separated; for
 * [ArchiveFormat.PLAIN] and [ArchiveFormat.GZIP] the name the file gets).
 */
data class ToolRelease(
    val version: String,
    val url: URI,
    val bytes: Long,
    val checksum: Checksum,
    val format: ArchiveFormat,
    val executable: String,
) {
    /** A release pinned by its SHA-256 in hex. */
    constructor(
        version: String,
        url: URI,
        bytes: Long,
        sha256: String,
        format: ArchiveFormat,
        executable: String,
    ) : this(version, url, bytes, Checksum.Sha256(sha256), format, executable)
}

/** The tool a pointer of [ToolInstaller] names: its version and the absolute path of its executable. */
data class InstalledTool(
    val version: String,
    val executable: Path,
)

/** An install failed for a reason the user is told (an archive refused, the smoke test failed); readable message. */
class ToolInstallException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)
