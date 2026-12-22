package dev.sluide.pythontests.run

import dev.sluide.pythontests.holdsPytestConfig
import java.nio.file.Files
import java.nio.file.Path

/** pytest's "no config file": what it takes for one that sets nothing. */
private const val NO_CONFIG = "/dev/null"

/**
 * The options that make a rerun of the tests in [files] run as the first run did, whose [settings] pytest reported
 * (ADR 0218). pytest looks for its config and rootdir from what it is given, so the files of the failed tests alone
 * may lead to another config or rootdir than the first run's. A run without a config passes nothing unless a config
 * or a `setup.py` is in the way: forcing "none" has side effects of its own. Looks at files by name: a few stats and
 * reads per folder, no listing.
 */
internal fun rerunSettings(
    settings: RunSettings?,
    files: List<Path>,
): List<String> {
    // pytest expands `$NAME` in a rootdir, and refuses one that is no folder.
    if (settings == null || '$' in "${settings.rootdir}" || !Files.isDirectory(settings.rootdir)) return emptyList()
    val inifile = settings.inifile
    val rootdir = "--rootdir=${settings.rootdir}"
    if (inifile != null) return if (Files.isRegularFile(inifile)) listOf("-c$inifile", rootdir) else emptyList()
    val inTheWay =
        files
            .distinct()
            .flatMap { file ->
                generateSequence(file.parent) { it.parent }
                    .takeWhile { it != settings.rootdir && it.startsWith(settings.rootdir) }
                    .toList()
            }.distinct()
            .any(::movesPytest)
    if (!inTheWay) return emptyList()
    return listOfNotNull(
        "-c$NO_CONFIG",
        rootdir,
        settings.confcutdir?.takeIf(Files::isDirectory)?.let {
            "--confcutdir=$it"
        },
    )
}

/** Whether a run without a config that starts below [folder] takes its config or its rootdir from there. */
private fun movesPytest(folder: Path): Boolean =
    holdsPytestConfig(folder) || Files.isRegularFile(folder.resolve("setup.py"))
