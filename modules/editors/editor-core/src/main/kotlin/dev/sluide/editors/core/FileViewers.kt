package dev.sluide.editors.core

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.diff.CurrentText
import dev.sluide.editors.core.diff.SideBySideDiffView
import org.springframework.stereotype.Component
import java.io.IOException
import java.nio.file.Path
import java.util.IdentityHashMap
import kotlin.io.path.extension

/**
 * All available [FileViewer]s in the order they are asked: every specific viewer first, [DefaultTextFileViewer] last,
 * regardless of how Spring orders the beans.
 */
@Component
class FileViewers(
    viewers: List<FileViewer>,
    private val fallback: DefaultTextFileViewer,
) {
    private val specific = viewers.filterNot { it === fallback }
    private val namePatterns =
        IdentityHashMap<NamedFileViewer, List<Regex>>().apply {
            for (viewer in specific.filterIsInstance<NamedFileViewer>()) {
                put(viewer, viewer.fileNamePatterns.map { Regex(it.pattern, it.options + RegexOption.IGNORE_CASE) })
            }
        }
    private val weakMatches =
        IdentityHashMap<NamedFileViewer, FileMatch>().apply {
            for (viewer in specific.filterIsInstance<NamedFileViewer>()) {
                if (viewer.weakFileNamePatterns.isEmpty()) continue
                val extensions = (viewer as? ExtensionFileViewer)?.fileExtensions.orEmpty()
                put(viewer, FileMatch(extensions, namePatterns = viewer.weakFileNamePatterns))
            }
        }
    private val shebangViewers = specific.filter { it !is PathFileViewer }.filterIsInstance<ShebangViewer>()

    val viewers: List<FileViewer> = specific + fallback

    /**
     * The viewer to show [file] with, or `null` if none can, in which case the file is not opened: of the specific
     * viewers that can open it, the one its name matches best ([NameMatch]: path, then exact name, then extension,
     * then a code viewer's name pattern; a [PathFileViewer] takes part only if [PathFileViewer.matchesPath] accepts the file
     * (ADR 0074); a [NamedFileViewer] listing the file's name or matching one of its
     * [NamedFileViewer.fileNamePatterns] counts as an exact name, one matching one of its
     * [NamedFileViewer.weakFileNamePatterns] (and not its extensions) as a code viewer's name pattern, other viewers
     * than [CodeFileViewer]s as matching the extension), the first of equals; for a text file without an extension, else
     * the first [ShebangViewer] that opens the interpreter its shebang names (the file is read once for this;
     * [PathFileViewer]s are left out of this step); else
     * [DefaultTextFileViewer] if it can. A viewer that opens the file by its name thus always wins over one that would
     * open it by its shebang.
     */
    fun viewerFor(file: Path): FileViewer? {
        specific
            .filter { it.canOpen(file) && (it !is PathFileViewer || it.matchesPath(file)) }
            .minByOrNull { viewer ->
                when {
                    viewer is PathFileViewer -> NameMatch.PATH
                    viewer is NamedFileViewer && viewer.names(file) -> NameMatch.NAME
                    viewer is CodeFileViewer -> viewer.nameMatch(file) ?: NameMatch.EXTENSION
                    else -> weakMatches[viewer]?.nameMatch(file) ?: NameMatch.EXTENSION
                }
            }?.let { return it }
        if (file.extension.isNotEmpty() || shebangViewers.isEmpty()) return fallback.takeIf { it.canOpen(file) }
        // The fallback opens exactly the text files, which the sample already tells.
        val sample = readTextSample(file) ?: return null
        val interpreter = shebangInterpreter(firstLine(sample)) ?: return fallback
        return shebangViewers.firstOrNull { it.opensInterpreter(interpreter) } ?: fallback
    }

    /**
     * The viewer and the view of [file], for which [viewerFor] chose [viewer], for an open the user did not ask for
     * ([FileViewer.openSourceOnly]): the viewer's own view of that kind, else, if the viewer cannot promise one,
     * [DefaultTextFileViewer]'s plain text; `null` if that cannot open the file either.
     */
    @Throws(IOException::class)
    fun openSourceOnly(
        viewer: FileViewer,
        file: Path,
    ): Pair<FileViewer, FileView>? {
        viewer.openSourceOnly(file)?.let { return viewer to it }
        val plain = plainTextViewerFor(file) ?: return null
        return plain to plain.open(file)
    }

    /** The viewer of plain text for [file] when its own viewer has no view for an open the user did not ask for. */
    internal fun plainTextViewerFor(file: Path): DefaultTextFileViewer? = fallback.takeIf { it.canOpen(file) }

    /**
     * The viewer to show content of a file named [name] with, or `null` if none can: of the registered
     * [ContentFileViewer]s (the default text viewer last) that [open its content][ContentFileViewer.opensContent]
     * (a [PathFileViewer] only if its path matches), the one [viewerFor] ranks first by name.
     * The name alone decides; no file is looked at.
     */
    fun contentViewerFor(name: String): ContentFileViewer? {
        val path = Path.of(name)
        return specific
            .filterIsInstance<ContentFileViewer>()
            .filter { it.opensContent(name) }
            .filter { it !is PathFileViewer || it.matchesPath(path) }
            .minByOrNull { nameMatch(it as FileViewer, path) ?: NameMatch.EXTENSION }
            ?: fallback.takeIf { it.opensContent(name) }
    }

    /**
     * Shows [file] side by side with the original of [diff], highlighted like its code viewer would (ADR 0015).
     * `null` if no viewer can show the file or its viewer does not show plain or highlighted text.
     */
    @Throws(IOException::class)
    fun openDiff(
        file: Path,
        diff: TextDiff,
    ): DiffFileView? {
        val viewer = viewerFor(file)?.takeIf(::showsDiffs) ?: return null
        return SideBySideDiffView(CurrentText.File(file), highlighterOf(viewer), diff)
    }

    /**
     * Shows [current], the text of a file named [name], side by side with the original of [diff], e.g. a file as a
     * commit left it (ADR 0038). Read-only; the right side is [current], not the file. The highlighter is picked by the
     * name alone, as [viewerFor] would pick the viewer by name, without touching the disk: a name without an extension
     * that no viewer takes is looked at for a shebang in [current]. `null` if the viewer for the name does not show
     * text, e.g. for images.
     */
    fun openDiff(
        name: Path,
        current: String,
        diff: TextDiff,
    ): DiffFileView? {
        val viewer = viewerByName(name, current).takeIf(::showsDiffs) ?: return null
        return SideBySideDiffView(CurrentText.Fixed(current), highlighterOf(viewer), diff)
    }

    /**
     * The highlighter a diff of a file named [name] with the content [text] gets, picked by the name alone as for
     * [openDiff] of given texts, without touching the disk: `null` for names whose viewer does not show text (images)
     * or shows it without highlighting (plain text). Other modules' diff views, e.g. the review window (ADR 0168),
     * highlight with it.
     */
    fun highlighterFor(
        name: Path,
        text: String,
    ): SyntaxHighlighter? = viewerByName(name, text).takeIf(::showsDiffs)?.let(::highlighterOf)

    internal fun highlighterOf(viewer: FileViewer): SyntaxHighlighter? =
        when (viewer) {
            is SourceFileViewer -> viewer.sourceHighlighter
            else -> null
        }

    /**
     * The viewer [viewerFor] would pick for a file named [name] with the content [text], told without the file: by
     * the name as far as viewers tell it without reading the file (path, named, code and extension viewers; [name] may
     * be relative, e.g. `.github/workflows/ci.yml`), then by a shebang in [text] for names without an extension, else
     * [DefaultTextFileViewer].
     */
    internal fun viewerByName(
        name: Path,
        text: String,
    ): FileViewer {
        specific
            .mapNotNull { viewer -> nameMatch(viewer, name)?.let { viewer to it } }
            .minByOrNull { it.second }
            ?.let { return it.first }
        if (name.extension.isNotEmpty()) return fallback
        val interpreter = shebangInterpreter(text.lineSequence().first()) ?: return fallback
        return shebangViewers.firstOrNull { it.opensInterpreter(interpreter) } ?: fallback
    }

    /**
     * How [name] matches [viewer] without reading the file; `null` if it does not, or the viewer cannot tell. A
     * [PathFileViewer] is `null` unless its path matches and, if it is also an [ExtensionFileViewer], the extension
     * does.
     */
    private fun nameMatch(
        viewer: FileViewer,
        name: Path,
    ): NameMatch? =
        when {
            viewer is PathFileViewer -> {
                NameMatch.PATH.takeIf {
                    viewer.matchesPath(name) &&
                        (viewer !is ExtensionFileViewer || viewer.takes(name))
                }
            }

            viewer is NamedFileViewer && viewer.names(name) -> {
                NameMatch.NAME
            }

            viewer is CodeFileViewer -> {
                viewer.nameMatch(name)
            }

            viewer in weakMatches -> {
                weakMatches[viewer]?.nameMatch(name)
            }

            viewer is ExtensionFileViewer -> {
                NameMatch.EXTENSION.takeIf { viewer.takes(name) }
            }

            else -> {
                null
            }
        }

    /** Whether the extension of [file] is one of the [ExtensionFileViewer.fileExtensions]. */
    private fun ExtensionFileViewer.takes(file: Path): Boolean = file.extension.lowercase() in fileExtensions

    /**
     * Whether the name of [file] is one of the [NamedFileViewer.fileNames] or matches one of its
     * [NamedFileViewer.fileNamePatterns], ignoring case.
     */
    private fun NamedFileViewer.names(file: Path): Boolean {
        val name = file.fileName?.toString() ?: return false
        return fileNames.any { it.equals(name, ignoreCase = true) } ||
            namePatterns[this].orEmpty().any { it.matches(name) }
    }

    /** Whether files shown by [viewer] have diffs ([openDiff]) and change markers: those shown as text. */
    fun showsDiffs(viewer: FileViewer): Boolean =
        viewer is DefaultTextFileViewer ||
            viewer is SourceFileViewer
}
