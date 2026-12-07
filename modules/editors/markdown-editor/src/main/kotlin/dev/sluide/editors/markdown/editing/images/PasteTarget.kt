package dev.sluide.editors.markdown.editing.images

import dev.sluide.clipboardimages.ClipboardImage
import dev.sluide.clipboardimages.pngBytes
import dev.sluide.clipboardimages.withPngExtension
import dev.sluide.editors.markdown.editing.relativePath
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/** Where a pasted image goes: a plain file [name] ending in `.png` in an absolute [folder]. */
internal class PasteTarget(
    val name: String,
    val folder: Path,
)

/** What the paste dialog starts with; [projectFolder] is the base of the folder text, else the Markdown folder. */
internal class PasteDefaults(
    val name: String,
    val folder: Path,
    val projectFolder: Path?,
)

internal sealed interface TargetResult {
    class Valid(
        val target: PasteTarget,
    ) : TargetResult

    class Invalid(
        val message: String,
    ) : TargetResult
}

internal sealed interface SaveOutcome {
    class Saved(
        val file: Path,
    ) : SaveOutcome

    class Failed(
        val message: String,
    ) : SaveOutcome
}

private fun nameProblem(name: String): String? =
    when {
        name.isEmpty() -> "Enter a name."
        name.any { it.isISOControl() } -> "The name must not contain control characters."
        '/' in name || '\\' in name -> "The name must not contain / or \\."
        name == "." || name == ".." -> "“$name” cannot be used as a name."
        else -> null
    }

private fun exists(path: Path) = Files.exists(path, LinkOption.NOFOLLOW_LINKS)

/**
 * The target for the typed [name] and [folderText] in the paste dialog, or why not (shown in the dialog). The name is
 * trimmed, must be a plain file name and gets `.png` if it lacks it; the folder is relative to [base] (absolute is
 * kept, blank is [base]) and must not be a file; a name that is taken is refused: pasting never overwrites.
 */
internal fun resolveTarget(
    name: String,
    folderText: String,
    base: Path,
): TargetResult {
    val trimmed = name.trim()
    nameProblem(trimmed)?.let { return TargetResult.Invalid(it) }
    val fileName = withPngExtension(trimmed)
    val folder =
        try {
            base.resolve(folderText.trim().ifEmpty { "." }).normalize()
        } catch (_: InvalidPathException) {
            return TargetResult.Invalid("The folder is not a valid path.")
        }
    val file =
        try {
            folder.resolve(fileName)
        } catch (_: InvalidPathException) {
            return TargetResult.Invalid("The name contains characters the file system cannot store.")
        }
    return when {
        exists(folder) && !Files.isDirectory(folder) -> TargetResult.Invalid("“${folder.fileName}” is not a folder.")
        exists(file) -> TargetResult.Invalid("“$fileName” already exists in this folder.")
        else -> TargetResult.Valid(PasteTarget(fileName, folder))
    }
}

/** [folder] as the dialog shows it: relative to [project] with `/` if there is one (`.` for itself), else absolute. */
internal fun folderText(
    folder: Path,
    project: Path?,
): String = if (project == null) folder.toString() else relativePath(folder, project)

/**
 * Encodes [image] as PNG and writes it as [name] in [folder], creating the folder if missing. The file is created with
 * `CREATE_NEW`, so a name taken since the dialog is a failure, never an overwrite. Off the FX thread.
 */
internal fun saveImage(
    folder: Path,
    name: String,
    image: ClipboardImage,
): SaveOutcome =
    try {
        val bytes = pngBytes(image)
        Files.createDirectories(folder)
        val file = folder.resolve(name)
        Files.write(file, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
        SaveOutcome.Saved(file)
    } catch (e: FileAlreadyExistsException) {
        // Also what createDirectories throws for a folder (or one above it) that is a file: the exception's file tells.
        val taken = Path.of(e.file.toString())
        SaveOutcome.Failed(
            if (taken == folder.resolve(name)) {
                "“$name” already exists in this folder."
            } else {
                "“${taken.fileName}” is not a folder."
            },
        )
    } catch (e: IOException) {
        SaveOutcome.Failed("The image could not be saved: ${e.message}")
    } catch (_: InvalidPathException) {
        SaveOutcome.Failed("The name contains characters the file system cannot store.")
    }
