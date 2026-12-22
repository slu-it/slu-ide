package dev.sluide.pythontests.run

import dev.sluide.pythoncommon.missingVenvFolder
import dev.sluide.pythoncommon.projectRoot
import dev.sluide.pythoncommon.sitePackages
import dev.sluide.pythoncommon.venvOf
import java.io.IOException
import java.nio.file.DirectoryIteratorException
import java.nio.file.DirectoryStream
import java.nio.file.Files
import java.nio.file.Path

/** The names a virtual environment is looked for by when nothing may be listed. */
private val USUAL_VENVS = listOf(".venv", "venv", "env")

/** A folder with one of these is where a project's tests run from. */
private val WORKING_FOLDER_FILES = listOf("pyproject.toml", "setup.py", "setup.cfg")

/** More of a `pyvenv.cfg` is not read; a real one has a few lines. */
private const val MAX_VENV_CONFIG_BYTES = 1 shl 16

private val SYSTEM_PACKAGES = Regex("""\s*include-system-site-packages\s*=\s*true\s*""", RegexOption.IGNORE_CASE)

/** Where a path's runs take their python from and where they run. */
internal data class PythonProject(
    /** The project's folder, which holds or lacks the virtual environment; `null`: no project, `python3` runs. */
    val root: Path?,
    val venv: Path?,
    /** The working folder of a run. */
    val folder: Path,
)

/**
 * The project of [path], a file or folder, in [windowFolder] (ADR 0218). Its root is the interpreter's project
 * (ADR 0151) or the folder that lacks a virtual environment; the working folder is the nearest folder from the path up
 * to the root with a `pyproject.toml`, `setup.py` or `setup.cfg`, else the root. Without a project it is the window
 * folder. Lists and reads folders and files: off the FX thread.
 */
internal fun pythonProject(
    path: Path,
    windowFolder: Path,
): PythonProject {
    val window = windowFolder.toAbsolutePath().normalize()
    val given = path.toAbsolutePath().normalize()
    // The lookups start at the parent of what they are given, so a folder counts itself; a file holds nothing.
    val file = given.resolve("_")
    val root =
        projectRoot(file, window) ?: missingVenvFolder(file, window) ?: return PythonProject(null, null, window)
    val folder =
        generateSequence(file.parent) { it.parent }
            .takeWhile { it.startsWith(root) }
            .firstOrNull { folder -> WORKING_FOLDER_FILES.any { Files.isRegularFile(folder.resolve(it)) } }
    return PythonProject(root, venvOf(root), folder ?: root)
}

/**
 * Whether [folder] is or lies in a Python project below [windowFolder], as far as names tell: a `uv.lock`, a
 * `pyproject.toml` or the `pyvenv.cfg` of a virtual environment of a usual name, in it or above it. File stats only,
 * for an offer on the FX thread: listing a large folder takes long, so an environment of another name is not found.
 */
internal fun isInPythonProject(
    folder: Path,
    windowFolder: Path,
): Boolean =
    generateSequence(folder) { it.parent }
        .takeWhile { it.startsWith(windowFolder) }
        .any { above ->
            Files.isRegularFile(above.resolve("uv.lock")) ||
                Files.isRegularFile(above.resolve("pyproject.toml")) ||
                USUAL_VENVS.any { venv -> Files.isRegularFile(above.resolve(venv).resolve("pyvenv.cfg")) }
        }

internal fun pythonOf(venv: Path): Path = venv.resolve("bin").resolve("python")

/** Whether the python of [venv] can be started: a link to a python that is gone cannot. */
internal fun canRunPython(venv: Path): Boolean =
    pythonOf(venv).let { Files.isRegularFile(it) && Files.isExecutable(it) }

/**
 * Whether pytest is installed in [venv], by its files. A venv that sees the system's packages, or one without a
 * `site-packages` where CPython has it (PyPy's is elsewhere), counts as one with pytest: the runner says so if it is
 * not.
 */
internal fun hasPytest(
    venv: Path,
    list: (Path) -> DirectoryStream<Path> = Files::newDirectoryStream,
): Boolean =
    seesSystemPackages(venv) ||
        sitePackages(venv).isEmpty() ||
        packagesOf(venv, list).any { it == "pytest" || (it.startsWith("pytest-") && it.endsWith(".dist-info")) }

/** Whether `python -m pip` works in [venv]; a venv made by uv has no pip. */
internal fun hasPip(venv: Path): Boolean = packagesOf(venv).any { it == "pip" }

/** The names in the `site-packages` of [venv]. */
private fun packagesOf(
    venv: Path,
    list: (Path) -> DirectoryStream<Path> = Files::newDirectoryStream,
): Sequence<String> =
    sitePackages(venv).asSequence().flatMap { folder ->
        try {
            list(folder).use { entries -> entries.map { it.fileName.toString() } }
        } catch (_: IOException) {
            emptyList()
        } catch (_: DirectoryIteratorException) {
            // What the listing throws once it is under way.
            emptyList()
        }
    }

private fun seesSystemPackages(venv: Path): Boolean =
    try {
        // venvOf has seen that it is a regular file.
        val bytes = Files.newInputStream(venv.resolve("pyvenv.cfg")).use { it.readNBytes(MAX_VENV_CONFIG_BYTES) }
        String(bytes, Charsets.UTF_8).lineSequence().any(SYSTEM_PACKAGES::matches)
    } catch (_: IOException) {
        false
    }

/** What a notice and a tab call [folder]. */
internal fun displayName(folder: Path): String = (folder.fileName ?: folder).toString()
