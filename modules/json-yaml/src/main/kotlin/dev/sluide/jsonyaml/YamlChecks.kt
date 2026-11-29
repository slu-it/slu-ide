package dev.sluide.jsonyaml

import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.error.YAMLException
import java.io.StringReader

/** The YAML checks behind the live diagnostics: the first syntax error and the findings for valid text. */
object YamlChecks {
    /** Deeper nesting is an error, as in the preview. */
    internal const val MAX_DEPTH = 200

    private const val CANCEL_INTERVAL = 1024

    internal fun options() =
        LoaderOptions().apply {
            setProcessComments(false)
            // The default (3 MB) would reject large files the editor shows.
            codePointLimit = Int.MAX_VALUE
        }

    /**
     * Findings of [text], sorted by start, at most [JsonChecks.MAX_FINDINGS]; [cancelled] is asked every 1024 events
     * and ends the check early (what was found stays). SnakeYAML's event stream is read, never composed: aliases are
     * not expanded.
     */
    fun check(
        text: String,
        cancelled: () -> Boolean = { false },
    ): List<Finding> {
        val offsets = YamlOffsets(text)
        val walk = YamlEventWalk(text, offsets)
        try {
            var events = 0
            for (event in Yaml(options()).parse(StringReader(text))) {
                if (++events % CANCEL_INTERVAL == 0 && cancelled()) break
                if (!walk.accept(event)) break
                if (walk.findings.size >= JsonChecks.MAX_FINDINGS) break
            }
        } catch (e: YAMLException) {
            val problem = yamlProblem(e, offsets, text.length)
            walk.syntax(problem.offset, problem.message)
        } catch (_: NumberFormatException) {
            // Integer.parseInt of an escape's hex digits throws in two cases: a \U above 7FFFFFFF, or an escape letter
            // (x, u, U) that is the last character of the text
            val beyond = beyondUnicode(text)
            if (beyond != null) {
                val escape = text.substring(beyond.first, beyond.last + 1)
                walk.findings.add(
                    Finding(
                        beyond.first,
                        beyond.last + 1,
                        FindingSeverity.ERROR,
                        "the escape $escape is beyond Unicode",
                        "syntax",
                    ),
                )
            } else {
                walk.syntax(text.length, "unfinished escape sequence at the end of the text")
            }
        }
        return walk.findings.sortedBy { it.start }.take(JsonChecks.MAX_FINDINGS)
    }

    /** `\U` and eight hex digits behind an even run of backslashes (an odd run in all makes the `\U` an escape). */
    private val unicodeEscape = Regex("""(?<!\\)(?:\\\\)*(\\U[0-9a-fA-F]{8})""")

    /**
     * The range of the first `\U` escape of [text] with a value above `7FFFFFFF`, which SnakeYAML cannot read. It is
     * found by the text alone: a copy of it in a single-quoted scalar or a comment before the real one is taken.
     */
    private fun beyondUnicode(text: String): IntRange? =
        unicodeEscape
            .findAll(text)
            .mapNotNull { it.groups[1]?.range }
            .firstOrNull { text.substring(it.first + 2, it.last + 1).toLong(16) > Int.MAX_VALUE }
}
