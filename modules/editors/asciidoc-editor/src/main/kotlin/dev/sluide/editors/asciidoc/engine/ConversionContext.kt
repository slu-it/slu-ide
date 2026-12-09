package dev.sluide.editors.asciidoc.engine

import org.asciidoctor.ast.Cursor
import java.io.IOException
import java.nio.file.Path

/** One file an include read: [id] numbers it in its conversion, [mainLine] is the outermost `include::` line. */
internal class IncludeOccurrence(
    val id: Int,
    val file: Path,
    val mainLine: Int,
    /** The include whose file holds the directive; null for a directive in the main file. */
    val parent: IncludeOccurrence?,
    /** The selected text pushed into the document. */
    val text: String,
)

/**
 * What one conversion collects while Asciidoctor runs its extensions and logs on the converting thread. One
 * Asciidoctor instance serves every conversion, so its extensions and log handler find the conversion of their thread
 * in [current]. [root] and [mainFile] are absolute and normalized.
 */
internal class ConversionContext(
    val root: Path,
    val mainFile: Path,
    val text: String,
) {
    /** The root with links resolved; null when it does not exist, and then nothing is included. */
    val realRoot: Path? = realPathOrNull(root)

    /** The main file with links resolved, where every include chain starts; null when it is not on disk. */
    val realMain: Path? = realPathOrNull(mainFile)

    val occurrences = mutableListOf<IncludeOccurrence>()

    /** The files includes named inside the root that do not exist, as paths under [realRoot]. */
    val missing = linkedSetOf<Path>()

    /** What the includes of this conversion may still read ([RootIncludes.MAX_TOTAL_BYTES] in all). */
    var includeBytesLeft = RootIncludes.MAX_TOTAL_BYTES
    val problems = mutableListOf<AsciidocProblem>()
    val diagrams = mutableListOf<DiagramBlock>()

    /**
     * The 0-based line in the main file of what [cursor] points at: its own line in the main file, the outermost
     * `include::` line for a cursor in an included file ([RootIncludes] pushes those as `<path>@<id>`).
     */
    fun mainLine(cursor: Cursor): Int {
        val id = cursor.path?.substringAfterLast('@', "")?.toIntOrNull()
        return id?.let { occurrences[it - 1].mainLine } ?: (cursor.lineNumber - 1)
    }

    private val lines: List<String> by lazy { text.split('\n') }

    /** The main file's 0-based [line] without its line break. */
    fun lineText(line: Int): String = lines[line]

    companion object {
        private val local = ThreadLocal<ConversionContext?>()

        /** The conversion running on this thread, null outside one. */
        fun current(): ConversionContext? = local.get()

        fun <T> runWith(
            context: ConversionContext,
            block: () -> T,
        ): T {
            local.set(context)
            try {
                return block()
            } finally {
                local.remove()
            }
        }

        /** [path] with links resolved; null when it does not exist or cannot be read. */
        fun realPathOrNull(path: Path): Path? =
            try {
                path.toRealPath()
            } catch (_: IOException) {
                null
            }
    }
}
