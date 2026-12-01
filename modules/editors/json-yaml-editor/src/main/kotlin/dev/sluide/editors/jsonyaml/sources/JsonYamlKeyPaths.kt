package dev.sluide.editors.jsonyaml.sources

import dev.sluide.editors.intelligence.KeyPathCopy
import dev.sluide.editors.intelligence.KeyPathCrumb
import dev.sluide.editors.intelligence.KeyPathLookup
import dev.sluide.editors.intelligence.KeyPathPlace
import dev.sluide.editors.intelligence.KeyPathSource
import dev.sluide.editors.intelligence.KeyPathTarget
import dev.sluide.jsonyaml.JsonDialect
import dev.sluide.jsonyaml.KeyPathFind
import dev.sluide.jsonyaml.KeyPathIndex
import dev.sluide.jsonyaml.KeyPathNotation
import dev.sluide.jsonyaml.KeyPaths
import dev.sluide.jsonyaml.PathSegment
import dev.sluide.jsonyaml.jsonDialectOf

/**
 * The key paths of JSON editors (ADR 0197): json-yaml's `KeyPaths.json` with the dialect of the file's name, taken at
 * each run because a rename within the source runs it again.
 */
internal val jsonKeyPathSource =
    KeyPathSource { path, text, cancelled ->
        val dialect = jsonDialectOf(path) ?: JsonDialect.STRICT
        KeyPaths.json(text, dialect, cancelled)?.let {
            JsonYamlKeyPathLookup(
                it,
                linePrefix =
                    dialect == JsonDialect.LINES,
            )
        }
    }

/** The key paths of YAML editors (ADR 0197): json-yaml's `KeyPaths.yaml`; several documents get a `doc N` prefix. */
internal val yamlKeyPathSource =
    KeyPathSource { _, text, cancelled ->
        KeyPaths.yaml(text, cancelled)?.let { JsonYamlKeyPathLookup(it, linePrefix = false) }
    }

/** json-yaml's [index] for the editor: crumb labels, the `doc N` / `line N` prefix, the four copies with their reasons. */
internal class JsonYamlKeyPathLookup(
    private val index: KeyPathIndex,
    private val linePrefix: Boolean,
) : KeyPathLookup {
    override fun at(offset: Int): KeyPathPlace? {
        val at = index.at(offset) ?: return null
        val prefix =
            when {
                linePrefix -> "line ${at.document + 1}"
                index.documents > 1 -> "doc ${at.document + 1}"
                else -> null
            }
        val crumbs =
            if (at.segments.isEmpty()) {
                listOf(KeyPathCrumb("root", at.rootOffset))
            } else {
                at.segments.mapIndexed { i, segment -> KeyPathCrumb(label(segment), at.jumpOffsets[i]) }
            }
        return KeyPathPlace(prefix, crumbs, copies(at.segments), KeyPathNotation.jq(at.segments))
    }

    override fun find(
        query: String,
        near: Int,
    ): KeyPathTarget =
        when (val found = index.find(query, near)) {
            is KeyPathFind.Found -> KeyPathTarget.Found(found.offset)
            is KeyPathFind.NotFound -> KeyPathTarget.NotFound(found.message)
        }

    private fun copies(path: List<PathSegment>): List<KeyPathCopy> {
        val reason =
            when {
                path.isEmpty() -> "at the root"
                path.any { it is PathSegment.Key && !it.isString } -> "a key that is not a string"
                else -> null
            }
        return NOTATIONS.map { (label, notation) ->
            val text = notation(path)
            when {
                reason != null -> KeyPathCopy(label, null, reason)
                text == null -> KeyPathCopy(label, null, "not expressible in this notation")
                else -> KeyPathCopy(label, text)
            }
        }
    }

    private fun label(segment: PathSegment): String =
        when (segment) {
            is PathSegment.Index -> "[${segment.index}]"
            is PathSegment.Key -> if (segment.isString) escapedAndCut(segment.name) else segment.name
        }

    /** [name] with control characters escaped, cut after 40 characters with `…`, never inside a character or an escape. */
    private fun escapedAndCut(name: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < name.length) {
            val codePoint = name.codePointAt(i)
            val piece = escape(codePoint)
            if (out.length + piece.length > MAX_LABEL) return out.append('…').toString()
            out.append(piece)
            i += Character.charCount(codePoint)
        }
        return out.toString()
    }

    private fun escape(codePoint: Int): String =
        when {
            codePoint == '\n'.code -> "\\n"
            codePoint == '\r'.code -> "\\r"
            codePoint == '\t'.code -> "\\t"
            Character.isISOControl(codePoint) -> "\\u%04x".format(codePoint)
            else -> String(Character.toChars(codePoint))
        }

    private companion object {
        const val MAX_LABEL = 40

        val NOTATIONS: List<Pair<String, (List<PathSegment>) -> String?>> =
            listOf(
                "jq / yq" to KeyPathNotation::jq,
                "JSONPath" to KeyPathNotation::jsonPath,
                "JSON Pointer" to KeyPathNotation::pointer,
                "Dotted" to KeyPathNotation::dotted,
            )
    }
}
