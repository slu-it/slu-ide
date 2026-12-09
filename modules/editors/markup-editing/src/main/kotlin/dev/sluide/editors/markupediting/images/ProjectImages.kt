package dev.sluide.editors.markupediting.images

import dev.sluide.editors.markupediting.relativePath
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale

/** How many image files the project scan reads at most (ADR 0206). */
internal const val IMAGE_LIMIT = 10_000

private val IMAGE_EXTENSIONS = listOf("png", "jpg", "jpeg", "gif", "svg", "webp", "bmp", "ico")

/** The extensions of the image types, lower case, without the dot. */
internal fun imageExtensions(): List<String> = IMAGE_EXTENSIONS

/** Folders the scan does not enter besides those starting with a dot: dependencies and build output. */
private val SKIPPED_FOLDERS = setOf("node_modules", "build", "target", "out", "dist")

/** The image files found under a root, nearest first; [capped] when more than the limit exist. */
internal class ImageScan(
    val files: List<Path>,
    val capped: Boolean,
)

/** One row of the image chooser: the [file], its [label] (the path from the document's folder) and its folder [detail]. */
internal class ImageChoice(
    val file: Path,
    val label: String,
    val detail: String,
)

/** Whether [path] names an image by its extension (png, jpg, jpeg, gif, svg, webp, bmp, ico), in any case. */
internal fun isImageFile(path: Path): Boolean =
    path.toString().substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS

/**
 * The image files under [root], regular files only: dot folders and [SKIPPED_FOLDERS] are not entered (the root itself
 * is), symbolic links are not followed (the root is walked at its real path and the hits mapped back under [root]), and
 * only names are read. At most [limit] are returned, with [ImageScan.capped] if there were more; a scan that
 * [cancelled] ends early returns what it has. Sorted by the distance of their path from [from] (fewest names in the
 * relative path, then fewest `..`), then by that path.
 */
internal fun scanImages(
    root: Path,
    from: Path,
    limit: Int = IMAGE_LIMIT,
    cancelled: () -> Boolean = { false },
): ImageScan {
    // A project reached through a link is walked at its real place: the walk does not follow links, not even the start.
    val realRoot =
        try {
            root.toRealPath()
        } catch (_: IOException) {
            return ImageScan(emptyList(), false)
        }
    val found = mutableListOf<Path>()
    var capped = false
    val visitor =
        object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(
                dir: Path,
                attrs: BasicFileAttributes,
            ): FileVisitResult {
                if (cancelled()) return FileVisitResult.TERMINATE
                val skipped =
                    dir != realRoot && dir.fileName.toString().let { it.startsWith(".") || it in SKIPPED_FOLDERS }
                return if (skipped) FileVisitResult.SKIP_SUBTREE else FileVisitResult.CONTINUE
            }

            override fun visitFile(
                file: Path,
                attrs: BasicFileAttributes,
            ): FileVisitResult {
                if (!attrs.isRegularFile || !isImageFile(file)) return FileVisitResult.CONTINUE
                if (found.size >= limit) {
                    capped = true
                    return FileVisitResult.TERMINATE
                }
                found.add(file)
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(
                file: Path,
                exc: IOException,
            ): FileVisitResult = FileVisitResult.CONTINUE
        }
    Files.walkFileTree(realRoot, visitor)
    val files = found.map { root.resolve(realRoot.relativize(it).toString()) }
    return ImageScan(files.sortedWith(nearestFirst(from)), capped)
}

private fun nearestFirst(from: Path): Comparator<Path> {
    fun parts(path: Path) = relativePath(path, from).split('/')
    return compareBy<Path>({ parts(it).size }, { parts(it).count { part -> part == ".." } }, { relativePath(it, from) })
}

/** The rows for [scan]: label the path from [documentFolder] with `/`, detail its folder (`.` for the folder itself). */
internal fun imageChoices(
    scan: ImageScan,
    documentFolder: Path,
): List<ImageChoice> =
    scan.files.map { file ->
        val label = relativePath(file, documentFolder)
        ImageChoice(file, label, label.substringBeforeLast('/', "").ifEmpty { "." })
    }

/** The placeholder of the image chooser when the scan stopped at [limit] files and nothing matches. */
internal fun cappedPlaceholder(limit: Int): String = "First ${"%,d".format(Locale.ROOT, limit)} images: none matches"
