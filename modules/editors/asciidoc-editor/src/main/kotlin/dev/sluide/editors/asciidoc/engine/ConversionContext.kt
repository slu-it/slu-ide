package dev.sluide.editors.asciidoc.engine

import dev.sluide.editors.intelligence.SourceSeverity
import org.asciidoctor.ast.Cursor
import org.asciidoctor.log.LogHandler
import org.asciidoctor.log.LogRecord
import org.asciidoctor.log.Severity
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

    private val lineStarts: IntArray by lazy {
        val starts = mutableListOf(0)
        text.forEachIndexed { index, char -> if (char == '\n') starts += index + 1 }
        starts.toIntArray()
    }

    /**
     * The 0-based line of the first match of [pattern] in the main text, else the `include::` line of the first
     * included text that matches; null without a match.
     */
    fun lineOf(pattern: Regex): Int? =
        pattern.find(text)?.let { match ->
            val index = lineStarts.binarySearch(match.range.first)
            if (index >= 0) index else -index - 2
        } ?: occurrences.firstOrNull { pattern.containsMatchIn(it.text) }?.mainLine

    /** Records an Asciidoctor log record as a problem, if it is one: warnings and up, and unresolved references. */
    fun record(record: LogRecord) {
        val message = record.message
        val severity =
            when (record.severity) {
                Severity.ERROR, Severity.FATAL -> SourceSeverity.ERROR

                Severity.WARN -> SourceSeverity.WARNING

                // Asciidoctor reports an unresolved cross reference at INFO; for the writer it is a broken link.
                Severity.INFO -> SourceSeverity.WARNING.takeIf { message.startsWith(INVALID_REFERENCE) } ?: return

                else -> return
            }
        problems += AsciidocProblem(record.cursor?.let(::mainLine) ?: searchLine(message), severity, message)
    }

    /**
     * Asciidoctor logs a missing attribute and an invalid cross reference without a line: their text has it, in the
     * main file or an included one.
     */
    private fun searchLine(message: String): Int? {
        MISSING_ATTRIBUTE.find(message)?.let { return lineOf(Regex(Regex.escape("{${it.groupValues[1]}}"))) }
        if (!message.startsWith(INVALID_REFERENCE)) return null
        val target = Regex.escape(message.removePrefix(INVALID_REFERENCE))
        return lineOf(Regex("""xref:$target\[|<<$target(?:>>|,)"""))
    }

    companion object {
        private const val INVALID_REFERENCE = "possible invalid reference: "
        private val MISSING_ATTRIBUTE = Regex("""missing attribute: (\S+)$""")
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

/** The log handler of the engine's one Asciidoctor: hands each record to the conversion of the logging thread. */
internal object ConversionLog : LogHandler {
    override fun log(logRecord: LogRecord) {
        ConversionContext.current()?.record(logRecord)
    }
}
