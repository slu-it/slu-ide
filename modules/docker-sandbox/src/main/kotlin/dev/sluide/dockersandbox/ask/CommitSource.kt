package dev.sluide.dockersandbox.ask

import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * The path of [repository] below [projectFolder] (real paths, joined with `/`, empty when they are the same folder),
 * or null when the sandbox cannot see the repository: it is not inside the project folder, or its git data is not
 * (a submodule's or linked worktree's `.git` file points elsewhere). Reads the file system.
 */
internal fun repositoryInProject(
    repository: Path,
    projectFolder: Path?,
): String? {
    if (projectFolder == null) return null
    return try {
        val realProject = projectFolder.toRealPath()
        val realRepository = repository.toRealPath()
        if (!realRepository.startsWith(realProject)) return null
        if (!gitDataInside(realRepository.resolve(".git"), realProject)) return null
        realProject.relativize(realRepository).joinToString("/")
    } catch (_: IOException) {
        null
    } catch (_: InvalidPathException) {
        // A `gitdir:` or `commondir` value git would refuse too, e.g. with a NUL character.
        null
    }
}

/** Whether the git data [dotGit] stands for (itself, or the directory its `gitdir:` line names) is in [project]. */
private fun gitDataInside(
    dotGit: Path,
    project: Path,
): Boolean {
    if (Files.isDirectory(dotGit)) return dotGit.toRealPath().startsWith(project)
    // A missing `.git` throws NoSuchFileException, which the caller turns into null like any unreadable one.
    val line =
        Files
            .readString(dotGit)
            .lineSequence()
            .first()
    if (!line.startsWith("gitdir:")) return false
    val gitdir = dotGit.parent.resolve(line.removePrefix("gitdir:").trim()).toRealPath()
    if (!gitdir.startsWith(project)) return false
    val commondir = gitdir.resolve("commondir")
    if (!Files.isRegularFile(commondir)) return true
    return gitdir.resolve(Files.readString(commondir).trim()).toRealPath().startsWith(project)
}
