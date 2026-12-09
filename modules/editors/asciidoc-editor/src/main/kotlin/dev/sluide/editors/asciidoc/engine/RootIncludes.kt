package dev.sluide.editors.asciidoc.engine

import dev.sluide.editors.intelligence.SourceSeverity
import org.asciidoctor.ast.Document
import org.asciidoctor.extension.IncludeProcessor
import org.asciidoctor.extension.PreprocessorReader
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * Handles every `include::` (ADR 0210), so includes also work in SECURE mode, where Asciidoctor reads none itself.
 * Reads only regular files whose real path lies inside the conversion's root; refuses URLs, paths outside the root
 * (also through links), missing files, loops, chains deeper than [MAX_DEPTH], more than [MAX_INCLUDES] includes,
 * files over [MAX_FILE_BYTES] and files past [MAX_TOTAL_BYTES] read in one conversion.
 * A refused include leaves Asciidoctor's "Unresolved directive" line in the page and an error on the directive's
 * line. `lines` and `tag`/`tags` are applied here ([IncludeSelection]), `leveloffset` and `indent` by Asciidoctor.
 *
 * Every block of an included file maps to the outermost `include::` line: the text is pushed with the path
 * `<relative path>@<occurrence id>`, which the cursors of its blocks carry ([ConversionContext.mainLine]).
 */
internal class RootIncludes : IncludeProcessor() {
    override fun handles(target: String): Boolean = true

    override fun process(
        document: Document,
        reader: PreprocessorReader,
        target: String,
        attributes: Map<String, Any>,
    ) {
        val context = checkNotNull(ConversionContext.current()) { "An include outside a conversion: $target" }
        // Preprocessing reads one file at a time, so the latest include of the reader's file is the open one.
        val parent = context.occurrences.lastOrNull { it.file.toString() == reader.file }
        // The reader is past the directive already and counts from 1.
        val mainLine = parent?.mainLine ?: (reader.lineNumber - 2)

        fun refuse(reason: String) {
            reader.restoreLine(unresolved(target, parent?.file ?: context.mainFile))
            context.problems += AsciidocProblem(mainLine, SourceSeverity.ERROR, "$reason: $target")
        }

        if (URL_SCHEME.containsMatchIn(target)) return refuse("URL includes are not read")
        if (context.occurrences.size >= MAX_INCLUDES) return refuse("More than $MAX_INCLUDES includes")
        val resolved =
            when (val outcome = resolve(context, reader.dir, target)) {
                is Target.Refused -> return refuse(outcome.reason)
                is Target.Readable -> outcome
            }
        val file = resolved.file
        val chain = generateSequence(parent) { it.parent }.toList()
        if (file == context.realMain || chain.any { it.file == file }) return refuse("Include loop")
        if (chain.size >= MAX_DEPTH) return refuse("Include deeper than $MAX_DEPTH levels")
        // Never more than the cap, nor than the conversion's budget has left, plus the byte that tells it is over.
        val limit = minOf(MAX_FILE_BYTES, context.includeBytesLeft)
        val bytes =
            try {
                Files.newInputStream(file).use { it.readNBytes(limit + 1) }
            } catch (_: IOException) {
                return refuse("Include not readable")
            }
        if (bytes.size > MAX_FILE_BYTES) return refuse("Include too large")
        if (bytes.size > limit) return refuse("Includes too large in total")
        context.includeBytesLeft -= bytes.size
        // Asciidoctor strips a UTF-8 byte order mark from the pushed text itself.
        val selected = IncludeSelection.select(String(bytes, Charsets.UTF_8), attributes)
        val occurrence = IncludeOccurrence(context.occurrences.size + 1, file, mainLine, parent, selected.text)
        context.occurrences += occurrence
        for (tag in selected.missingTags) {
            context.problems +=
                AsciidocProblem(mainLine, SourceSeverity.WARNING, "Tag '$tag' not found in include: $target")
        }
        // Asciidoctor registers the include under its path without the extension: an interdocument xref to the
        // included file then links inside this page.
        reader.pushInclude(selected.text, file.toString(), "${resolved.relative}@${occurrence.id}", 1, attributes)
    }

    private sealed interface Target {
        data class Readable(
            val file: Path,
            val relative: Path,
        ) : Target

        data class Refused(
            val reason: String,
        ) : Target
    }

    /**
     * The real path of [target] resolved against [dir] (the including file's folder) when it is a regular file inside
     * the root, else why it is refused. The lexical check comes first, so a path outside is refused as outside
     * whether it exists or not.
     */
    private fun resolve(
        context: ConversionContext,
        dir: String,
        target: String,
    ): Target {
        val candidate =
            try {
                // Asciidoctor's reader gives an absolute folder: the base folder, or the including file's.
                context.mainFile.parent
                    .resolve(dir)
                    .resolve(target)
                    .normalize()
            } catch (_: InvalidPathException) {
                return Target.Refused(NOT_FOUND)
            }
        val realRoot = context.realRoot ?: return Target.Refused(OUTSIDE)
        if (!candidate.startsWith(context.root) && !candidate.startsWith(realRoot)) return Target.Refused(OUTSIDE)
        val real =
            try {
                candidate.toRealPath()
            } catch (_: IOException) {
                missingInRoot(candidate, realRoot)?.let(context.missing::add)
                return Target.Refused(NOT_FOUND)
            }
        return when {
            !real.startsWith(realRoot) -> Target.Refused(OUTSIDE)
            !Files.isRegularFile(real) -> Target.Refused(NOT_FOUND)
            else -> Target.Readable(real, realRoot.relativize(real))
        }
    }

    /**
     * The real path a missing [candidate] would have, when its nearest existing folder lies inside [realRoot]; listed
     * with the included files, so that creating it later can update the page. Null behind a link out of the root.
     */
    private fun missingInRoot(
        candidate: Path,
        realRoot: Path,
    ): Path? {
        // The walk ends at the root at the latest: the candidate lies lexically inside it, and it exists.
        for (folder in generateSequence(candidate.parent) { it.parent }) {
            val real = ConversionContext.realPathOrNull(folder) ?: continue
            return real.resolve(folder.relativize(candidate)).takeIf { real.startsWith(realRoot) }
        }
        return null
    }

    private fun unresolved(
        target: String,
        including: Path,
    ) = "Unresolved directive in ${including.fileName} - include::$target[]"

    companion object {
        const val MAX_DEPTH = 64
        const val MAX_INCLUDES = 1000

        /** The most one included file may hold, as a `$schema` file (ADR 0200). */
        const val MAX_FILE_BYTES = 5 shl 20

        /** The most all includes of one conversion may read together. */
        const val MAX_TOTAL_BYTES = 16 shl 20
        private const val OUTSIDE = "Include outside the project"
        private const val NOT_FOUND = "Include not found"

        // A scheme of two or more letters (`https:`, `file:`, `data:`), so a Windows drive letter is no URL.
        private val URL_SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]+:")
    }
}
