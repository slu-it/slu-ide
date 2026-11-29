package dev.sluide.jsonschema.validate

import dev.sluide.jsonyaml.JsonArray
import dev.sluide.jsonyaml.JsonObject
import dev.sluide.jsonyaml.JsonScalar
import dev.sluide.jsonyaml.JsonValue
import dev.sluide.jsonyaml.ScalarKind
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeFactory
import java.math.BigDecimal
import java.math.BigInteger

/**
 * The library's input for a document: [node] and the instance paths (as the names of the steps from the root) of the
 * values that cannot be judged, [unknown], and those of the objects with a `<<` member, [merged]. A YAML alias is not expanded, so it is a null node whose own findings are
 * dropped afterwards: "validates as anything" (a missing node would instead fail `required`). A number the tree
 * keeps as written but we cannot read (`.inf`, `.nan`) is treated the same.
 */
internal class ConvertedTree(
    val node: JsonNode,
    val unknown: Set<List<String>>,
    val merged: Set<List<String>>,
)

internal object TreeConverter {
    private val factory = JsonNodeFactory.instance

    // The step names from the root to a node, as a chain so that a step costs one small object, not a list copy.
    private class Steps(
        val name: String,
        val up: Steps?,
    ) {
        fun toList(): List<String> = generateSequence(this) { it.up }.map { it.name }.toList().asReversed()
    }

    // A value of the tree still to convert: the steps that lead to it and what to do with its node.
    private class Work(
        val value: JsonValue,
        val steps: Steps?,
        val attach: (JsonNode) -> Unit,
    )

    /**
     * Converts [root] without recursion: a deep document cannot overflow the stack. With [mergeKeys] (a YAML
     * document) the objects that have a `<<` member are noted.
     */
    fun convert(
        root: JsonValue,
        mergeKeys: Boolean = false,
    ): ConvertedTree {
        val unknown = mutableSetOf<List<String>>()
        val merged = mutableSetOf<List<String>>()
        var result: JsonNode? = null
        val stack = ArrayDeque<Work>()
        stack.addLast(Work(root, null) { result = it })
        while (stack.isNotEmpty()) {
            val work = stack.removeLast()
            when (val value = work.value) {
                is JsonObject -> {
                    val node = factory.objectNode()
                    work.attach(node)
                    if (mergeKeys &&
                        value.members.any { it.key == Ignored.MERGE_KEY }
                    ) {
                        merged += work.steps?.toList().orEmpty()
                    }
                    for (member in value.members.asReversed()) {
                        stack.addLast(Work(member.value, Steps(member.key, work.steps)) { node.set(member.key, it) })
                    }
                }

                is JsonArray -> {
                    val node = factory.arrayNode()
                    work.attach(node)
                    for ((index, item) in value.items.withIndex().reversed()) {
                        stack.addLast(Work(item, Steps(index.toString(), work.steps)) { node.add(it) })
                    }
                }

                is JsonScalar -> {
                    val node = scalar(value)
                    if (node == null) unknown += work.steps?.toList().orEmpty()
                    work.attach(node ?: factory.nullNode())
                }
            }
        }
        return ConvertedTree(checkNotNull(result), unknown, merged)
    }

    private fun scalar(value: JsonScalar): JsonNode? =
        when (value.kind) {
            ScalarKind.STRING -> factory.stringNode(value.text)
            ScalarKind.BOOLEAN -> factory.booleanNode(value.text.equals("true", ignoreCase = true))
            ScalarKind.NULL -> factory.nullNode()
            ScalarKind.INTEGER -> integer(value.text)?.let(factory::numberNode)
            ScalarKind.NUMBER -> decimal(value.text)?.let(factory::numberNode)
            ScalarKind.ALIAS -> null
        }

    // YAML core integers: decimal with an optional sign, `0x` hex and `0o` octal.
    private fun integer(text: String): BigInteger? =
        when {
            text.startsWith("0x") -> parse(text.substring(2), 16)
            text.startsWith("0o") -> parse(text.substring(2), 8)
            else -> parse(text, 10)
        }

    private fun parse(
        digits: String,
        radix: Int,
    ): BigInteger? =
        try {
            BigInteger(digits, radix)
        } catch (_: NumberFormatException) {
            null
        }

    private fun decimal(text: String): BigDecimal? =
        try {
            BigDecimal(text)
        } catch (_: NumberFormatException) {
            null
        }
}
