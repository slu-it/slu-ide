package dev.sluide.rustcommon

import java.nio.file.Path

/**
 * The window's [CargoToolchains] on a machine without cargo: no login shell, an empty environment, [home] for the home
 * folder and no Homebrew places, so `find()` is null wherever the test runs. For tests of what builds on the bean.
 */
fun toolchainsWithoutCargo(
    settings: CargoSettings,
    home: Path,
): CargoToolchains = CargoToolchains(settings, { null }, emptyMap(), home, emptyList())
