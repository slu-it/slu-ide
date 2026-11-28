package dev.sluide.jsonyaml

import org.yaml.snakeyaml.error.MarkedYAMLException
import org.yaml.snakeyaml.error.YAMLException
import org.yaml.snakeyaml.reader.ReaderException

/** A syntax problem SnakeYAML raised: the UTF-16 [offset] of its mark and the [message] without a line prefix. */
internal class YamlProblem(
    val offset: Int,
    val message: String,
)

/** `while parsing a block mapping`, the context SnakeYAML gives a problem. */
private val context = Regex("""^while (?:parsing|scanning) (?:an? )?(.+)$""")

/**
 * The problem of [e] in the preview's wording without its "Line N, column M:" prefix; where the context started on
 * another line than the problem, that line is named ("the block mapping started on line 1").
 */
internal fun yamlProblem(
    e: YAMLException,
    offsets: YamlOffsets,
    textLength: Int,
): YamlProblem =
    when (e) {
        is MarkedYAMLException -> {
            val mark = e.problemMark ?: e.contextMark
            val problem = (e.problem ?: e.context ?: "invalid YAML").trim()
            val contextMark = e.contextMark
            val started =
                if (e.problem != null && e.context != null && contextMark != null && mark != null &&
                    offsets.line(offsets.offset(contextMark)) != offsets.line(offsets.offset(mark))
                ) {
                    val what = context.find(e.context)?.let { it.groupValues[1] }
                    val line = offsets.line(offsets.offset(contextMark)) + 1
                    if (what != null) "; the $what started on line $line" else "; ${e.context} on line $line"
                } else {
                    ""
                }
            YamlProblem(mark?.let(offsets::offset) ?: textLength, problem + started)
        }

        is ReaderException -> {
            YamlProblem(
                offsets.ofCodePoint(e.position),
                "the character ${codePointLabel(e.codePoint)} is not allowed in YAML",
            )
        }

        else -> {
            YamlProblem(
                textLength,
                e.message
                    .orEmpty()
                    .lineSequence()
                    .first()
                    .trim()
                    .ifEmpty { "invalid YAML" },
            )
        }
    }
