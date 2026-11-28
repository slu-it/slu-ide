package dev.sluide.jsonyaml

import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.error.YAMLException
import java.io.StringReader

/** The work behind [SortKeys.yaml]: read the events, plan the moved members, write the result. */
internal class YamlSortKeys(
    private val maxLength: Int = FormatBuilder.MAX_LENGTH,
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
        val selection = scope.effective(text.length)
        val tracker = CaretTracker(caret.coerceIn(0, text.length))
        val offsets = YamlOffsets(text)
        val model = YamlSortModel(text, offsets, selection, tracker)
        try {
            for (event in Yaml(YamlChecks.options()).parse(StringReader(text))) if (!model.accept(event)) break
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
        SortPlan.write(SortPlan.region(start, end, nested), text, builder, cancelled)
        val built = builder.toString()
        return FormatFinish.finish(
            "Sort Keys",
            text,
            start,
            end,
            built,
            caret,
            keepsData = { true },
            anchor = { at ->
                tracker.member?.let { ContainerPlan.anchor(it, built, at) }
                    ?: CaretAnchor(FormatCaret.nonWhitespace(text, start, at))
            },
        )
    }
}
