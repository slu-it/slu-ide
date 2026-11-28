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
        }
        return walk.findings.sortedBy { it.start }.take(JsonChecks.MAX_FINDINGS)
    }
}
