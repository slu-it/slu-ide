package dev.sluide.jsonyaml

import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.error.YAMLException
import java.io.StringReader

/**
 * The work behind [SortKeys.yaml]: read the events, plan the moved members, write the result. [maxLength] is the size
 * guard's limit and [tamper] a seam for tests, applied to the built text before the re-checks.
 */
internal class YamlSortKeys(
    private val maxLength: Int = FormatBuilder.MAX_LENGTH,
    private val tamper: (String) -> String = { it },
) {
    fun sort(
        text: String,
        scope: FormatScope?,
        caret: Int,
        cancelled: () -> Boolean,
    ): FormatOutcome? = FormatFinish.guarded { build(text, scope, caret, cancelled) }

    private fun build(
        text: String,
        scope: FormatScope?,
        caret: Int,
        cancelled: () -> Boolean,
    ): FormatOutcome? {
        if (cancelled()) return null
        val selection = scope.effective(text.length)
        val tracker = CaretTracker(caret.coerceIn(0, text.length))
        val offsets = YamlOffsets(text)
        val model = YamlSortModel(text, offsets, selection, tracker)
        val input = YamlCanonical()
        try {
            var events = 0
            for (event in Yaml(YamlChecks.options()).parse(StringReader(text))) {
                if (++events % CANCEL_INTERVAL == 0 && cancelled()) return null
                input.accept(event)
                if (!model.accept(event)) break
            }
        } catch (e: YAMLException) {
            return FormatRefusals.syntaxError(text, yamlProblem(e, offsets, text.length).offset)
        }
        if (model.tooDeep) {
            return FormatOutcome.Refused(
                "The text is nested deeper than ${YamlChecks.MAX_DEPTH} levels.",
            )
        }
        var start = 0
        var end = text.length
        var nested: List<SortGroup> = model.roots
        if (selection != null && model.scopeStart >= 0) {
            nested = model.scopeGroups
            start = minOf(model.scopeStart, nested.firstOrNull()?.start ?: model.scopeStart)
            end = maxOf(model.scopeEnd, nested.lastOrNull()?.end ?: model.scopeEnd)
        }
        val builder = FormatBuilder(maxLength)
        if (!SortPlan.write(SortPlan.region(start, end, nested), text, builder, cancelled)) return null
        val built = tamper(builder.toString())
        val anchor = { at: Int ->
            val member = tracker.member
            if (member == null) {
                CaretAnchor(FormatCaret.nonWhitespace(text, start, at))
            } else {
                ContainerPlan.anchor(member, built, at)
            }
        }
        // Unchanged needs none of the checks: ask the common end first, without a re-check
        val probe = FormatFinish.finish("Sort Keys", text, start, end, built, caret, { true }, anchor)
        if (probe == FormatOutcome.Unchanged) return probe
        val output = YamlCanonical.of(text.substring(0, start) + built + text.substring(end), cancelled)
        if (output != null && output.stopped) return null
        if (output != null) aliasBeforeAnchor(input, output)?.let { return it }
        val keepsData = { _: String -> output != null && output.result() == input.result() }
        return FormatFinish.finish("Sort Keys", text, start, end, built, caret, keepsData, anchor)
    }

    /**
     * A refusal when the output has an alias without an earlier anchor that the input did not already have: the new
     * order put `*name` before `&name`. Aliases that were undefined in the input stay as they were.
     */
    private fun aliasBeforeAnchor(
        input: YamlCanonical,
        output: YamlCanonical,
    ): FormatOutcome.Refused? {
        val before = HashMap<String, Int>()
        for (name in input.undefinedAliases) before.merge(name, 1, Int::plus)
        for (name in output.undefinedAliases) {
            val left = before[name] ?: 0
            if (left >
                0
            ) {
                before[name] = left - 1
            } else {
                return FormatOutcome.Refused("Sorting would put *$name before &$name.")
            }
        }
        return null
    }

    private companion object {
        const val CANCEL_INTERVAL = 1024
    }
}
