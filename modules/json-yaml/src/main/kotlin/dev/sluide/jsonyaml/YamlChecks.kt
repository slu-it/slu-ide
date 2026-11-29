package dev.sluide.jsonyaml

import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.error.YAMLException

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
        val anchorWalk = YamlAnchorWalk(text, offsets)
        var finished = false
        try {
            var events = 0
            while (true) {
                val event = anchorWalk.parser.event
                if (event == null) {
                    finished = true
                    break
                }
                if (++events % CANCEL_INTERVAL == 0 && cancelled()) break
                if (!walk.accept(event)) break
                // it stops at the depth limit too, but the event walk has stopped there first
                anchorWalk.accept(event)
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
        // a text that is cut off (error, depth, cap, cancel) has no complete picture of what is used
        if (finished) anchorWarnings(anchorWalk.result(true), walk.findings)
        return walk.findings.sortedBy { it.start }.take(JsonChecks.MAX_FINDINGS)
    }

    /**
     * Adds a warning for each anchor that no alias uses and for each definition of a name that the document already
     * defined, as far as the cap leaves room: the other findings are never pushed out.
     */
    private fun anchorWarnings(
        index: YamlAnchorIndex,
        findings: MutableList<Finding>,
    ) {
        val room = JsonChecks.MAX_FINDINGS - findings.size
        val used = BooleanArray(index.anchors.size)
        for (alias in index.aliases) alias.anchor?.let { used[it] = true }
        val defined = HashSet<Pair<Int, String>>()
        var added = 0
        for ((i, anchor) in index.anchors.withIndex()) {
            val start = anchor.nameStart - 1
            if (!defined.add(anchor.document to anchor.name) && added++ < room) {
                findings.add(
                    Finding(
                        start,
                        anchor.nameEnd,
                        FindingSeverity.WARNING,
                        "&${anchor.name} is defined again; aliases below use this one.",
                        "redefined-anchor",
                    ),
                )
            }
            if (!used[i] && added++ < room) {
                findings.add(
                    Finding(
                        start,
                        anchor.nameEnd,
                        FindingSeverity.WARNING,
                        "Anchor &${anchor.name} is never used.",
                        "unused-anchor",
                    ),
                )
            }
        }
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
