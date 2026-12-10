package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.asciidoc.engine.AsciidocResult
import dev.sluide.editors.asciidoc.engine.ConversionContext
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import kotlin.io.path.nameWithoutExtension

/** The extra styles of an exported page, in their order, and the lines for the user about those left out. */
internal class ExportStyles(
    val styles: List<String>,
    val problems: List<String>,
)

/** The most a stylesheet of an export may have. */
private const val MAX_STYLE_BYTES = 5L shl 20

/**
 * The styles an export of [file] adds after the built-in ones (ADR 0210): the `:stylesheet:` of its conversion
 * [result] when it names a regular file inside [root], then `name.css` beside the file. Each is at most 5 MiB, has its
 * remote parts removed ([withoutRemote]; the page loads nothing remote) and counts once. The attribute is resolved as
 * Asciidoctor does (against `stylesdir`, relative to the document's folder) and read only from inside the root: the
 * document is untrusted input and must not make the export copy a file of the machine into a page. As the includes do
 * ([dev.sluide.editors.asciidoc.engine.RootIncludes]), the lexical check comes first, so that a path out of the root
 * is refused before any file system lookup (on Windows a UNC path would contact its host); then the real path, links
 * followed, must be inside the root's real path. [realPath] is that lookup.
 */
internal fun exportStyles(
    file: Path,
    result: AsciidocResult,
    root: Path,
    realPath: (Path) -> Path? = ConversionContext::realPathOrNull,
): ExportStyles {
    val styles = mutableListOf<String>()
    val problems = mutableListOf<String>()
    val seen = mutableSetOf<Path>()
    val absoluteRoot = root.toAbsolutePath().normalize()
    val realRoot = ConversionContext.realPathOrNull(absoluteRoot)

    // Lexically first, by the root as given or as the file system names it; then the real path, links followed.
    fun lexicallyInside(path: Path) = realRoot != null && (path.startsWith(absoluteRoot) || path.startsWith(realRoot))

    fun reallyInside(path: Path) = realRoot != null && path.startsWith(realRoot)

    fun add(
        candidate: Path?,
        shown: String,
        confined: Boolean,
    ) {
        val lexical = candidate?.normalize()
        val real = lexical?.takeIf { !confined || lexicallyInside(it) }?.let(realPath)
        if (real == null || (confined && !reallyInside(real))) {
            problems += "Stylesheet not inlined: $shown"
            return
        }
        if (!seen.add(real)) return
        val css = readLimited(real)
        if (css == null) {
            problems += "Stylesheet not inlined: $shown"
        } else {
            styles += withoutRemote(css).replace(STYLE_END, "<\\\\/$1")
        }
    }

    result.stylesheet?.takeIf(String::isNotBlank)?.let { named ->
        val folder = file.toAbsolutePath().normalize().parent
        val path =
            try {
                folder.resolve(result.stylesdir.orEmpty()).resolve(named)
            } catch (_: InvalidPathException) {
                null
            }
        add(path, named, confined = true)
    }
    val beside = file.resolveSibling(file.nameWithoutExtension + ".css")
    if (Files.isRegularFile(beside)) add(beside, beside.fileName.toString(), confined = false)
    return ExportStyles(styles, problems)
}

/** The text of the regular file [path] up to [MAX_STYLE_BYTES]; null for a folder, a larger file or an error. */
private fun readLimited(path: Path): String? {
    // Before opening: reading a named pipe would wait for a writer.
    if (!Files.isRegularFile(path)) return null
    return try {
        val bytes = Files.newInputStream(path).use { it.readNBytes(MAX_STYLE_BYTES.toInt() + 1) }
        if (bytes.size <= MAX_STYLE_BYTES) bytes.toString(Charsets.UTF_8) else null
    } catch (_: IOException) {
        null
    }
}

/** A `</style` in a stylesheet would end its element. */
private val STYLE_END = Regex("</(style)", RegexOption.IGNORE_CASE)
