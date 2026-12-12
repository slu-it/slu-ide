package dev.sluide.rustcommon

import dev.sluide.projecttrust.ProjectTrustCheck
import dev.sluide.projecttrust.TrustFinding
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.security.MessageDigest

/** The id the Rust tools ask [dev.sluide.projecttrust.ProjectTrust.allows] with. */
const val CARGO_TRUST_CHECK_ID = "cargo"

private const val MAX_FOLDERS = 20_000
private const val MAX_CONFIG_BYTES = 1 shl 20

// Files whose content cargo, rustup or rust-analyzer runs or follows: a rustc wrapper in a config, a custom toolchain
// `path`, rust-analyzer's own settings (rust-analyzer.toml, as the spike recordings show).
private val CONFIG_FILES =
    listOf(".cargo/config.toml", ".cargo/config", "rust-toolchain.toml", "rust-toolchain", "rust-analyzer.toml")

/** The first MiB of [config], null if it cannot be read. */
internal fun readConfigFile(config: Path): ByteArray? =
    try {
        Files.newInputStream(config).use { it.readNBytes(MAX_CONFIG_BYTES) }
    } catch (_: IOException) {
        null
    }

/**
 * What cargo would run in a project: rust-analyzer and `cargo metadata` run build scripts and proc macros, and honour
 * `.cargo/config.toml` (e.g. `build.rustc-wrapper`). One finding per Cargo workspace root ([CargoRoots]) in the
 * folder; its fingerprint holds the hashes of the cargo configs and rustup toolchain files from the root up to the folder, so a changed or new
 * config asks again. The walk skips hidden folders, `target`, `node_modules`, `build`, `out` and symlinked folders,
 * goes 8 levels down, and it is not checkable (`null`) when interrupted or past the folder limit. It reads names and
 * the Cargo files only and runs nothing.
 */
@Component
class CargoTrustCheck internal constructor(
    private val maxFolders: Int,
    private val readManifest: (Path) -> List<String>?,
    private val readConfig: (Path) -> ByteArray?,
) : ProjectTrustCheck {
    @Autowired
    constructor() : this(MAX_FOLDERS, CargoRoots::readManifest, ::readConfigFile)

    override val id = CARGO_TRUST_CHECK_ID

    override val name = "Cargo"

    override fun check(folder: Path): List<TrustFinding>? {
        val top = folder.toAbsolutePath().normalize()
        val roots = sortedSetOf<Path>()
        val manifests = CargoManifests(readManifest)
        var visited = 0
        var complete = true

        fun walk(
            dir: Path,
            depth: Int,
        ) {
            if (!complete) return
            if (Thread.currentThread().isInterrupted || ++visited > maxFolders) {
                complete = false
                return
            }
            val children =
                try {
                    Files.list(dir).use { it.toList() }
                } catch (_: IOException) {
                    if (dir == top) complete = false
                    return
                }
            if (Files.isRegularFile(dir.resolve("Cargo.toml"))) roots.add(CargoRoots.workspaceRoot(dir, top, manifests))
            if (depth >= CargoCoverage.MAX_DEPTH) return
            for (child in children.sorted()) {
                if (CargoCoverage.skips(child.fileName.toString())) continue
                if (!Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) continue
                walk(child, depth + 1)
            }
        }
        walk(top, 0)
        if (!complete) return null
        val digests = HashMap<Path, String>()
        val findings = mutableListOf<TrustFinding>()
        for (root in roots) {
            if (Thread.currentThread().isInterrupted) return null
            val relative = top.relativize(root).joinToString("/").ifEmpty { "." }
            findings +=
                TrustFinding(
                    "Cargo builds in $relative",
                    "rust-analyzer runs its build scripts and proc macros; cargo follows its config",
                    "cargo\u0000$relative\u0000" + configsHash(root, top, digests),
                )
        }
        return findings
    }

    /**
     * The SHA-256 over every `.cargo/config(.toml)`, `rust-toolchain(.toml)` and `rust-analyzer.toml` file from [root] up to [top]: each
     * file's path and the digest of its content, which [digests] remembers for the whole check.
     */
    private fun configsHash(
        root: Path,
        top: Path,
        digests: MutableMap<Path, String>,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        for (dir in generateSequence(root) { it.parent }.takeWhile { it.startsWith(top) }) {
            for (name in CONFIG_FILES) {
                val config = dir.resolve(name)
                if (!Files.isRegularFile(config)) continue
                digest.update(top.relativize(config).joinToString("/").toByteArray())
                digest.update(0)
                digest.update(digests.getOrPut(config) { contentDigest(config) }.toByteArray())
                digest.update(0)
            }
        }
        return hex(digest.digest())
    }

    private fun contentDigest(config: Path): String {
        val content = readConfig(config) ?: return "unreadable"
        return hex(MessageDigest.getInstance("SHA-256").digest(content))
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
}
