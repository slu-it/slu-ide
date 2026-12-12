package dev.sluide.editors.rust

import dev.sluide.rustcommon.CargoSettings
import dev.sluide.rustcommon.CargoToolchain
import dev.sluide.rustcommon.CargoToolchains
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A [RustAnalyzerSpec] in [dir] over [RustFakes]: the cargo lookup answers [toolchain] and counts its calls, Retry's
 * forget is counted, the dispatch queues ([dispatch]); rust-analyzer is a custom executable once [useCustomAnalyzer]
 * made one.
 */
internal class RustSpecFixture(
    private val dir: Path,
) {
    val fakes = RustFakes(dir)
    val cargoSettings = CargoSettings(fakes.store)
    val installer = fakes.installer()
    val dispatch = QueuedDispatch()
    val cacheRoot: Path = dir.resolve("cache/rust-analyzer")

    @Volatile var toolchain: CargoToolchain? =
        CargoToolchain(
            Path.of("/opt/cargo/bin/cargo"),
            mapOf(
                "PATH" to "/opt/cargo/bin:/usr/bin",
                "RUSTUP_AUTO_INSTALL" to "0",
            ),
        )

    val lookups = CopyOnWriteArrayList<Unit>()
    val forgets = CopyOnWriteArrayList<Unit>()

    /** The real forget notification, as the window's [CargoToolchains] gives it (its lookup is not used). */
    val toolchains = CargoToolchains(cargoSettings)

    val spec =
        RustAnalyzerSpec(
            installer,
            fakes.settings,
            {
                lookups += Unit
                toolchain
            },
            {
                forgets += Unit
                toolchains.forget()
            },
            toolchains::onForget,
            cacheRoot,
            dispatch,
        )

    /** Makes an executable file with [script] the custom rust-analyzer; its path. */
    fun useCustomAnalyzer(script: String = "#!/bin/sh\n"): Path {
        val executable = dir.resolve("bin/rust-analyzer").file(script)
        Files.setPosixFilePermissions(executable, PosixFilePermissions.fromString("rwxr-xr-x"))
        fakes.settings.apply(executable.toString())
        return executable
    }
}
