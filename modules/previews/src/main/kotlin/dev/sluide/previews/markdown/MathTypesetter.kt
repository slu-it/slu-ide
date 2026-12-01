package dev.sluide.previews.markdown

import dev.sluide.editors.preview.runOffscreen
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper
import java.time.Duration

private val mapper: JsonMapper = JsonMapper.builder().build()

/** A formula to typeset for an export: its TeX source, in display mode or inline. */
internal class MathSource(
    val tex: String,
    val display: Boolean,
)

/** Typesets math for an export; blocking, never on the FX thread. */
internal fun interface MathTypesetter {
    /** The KaTeX HTML of each of the [math] formulas, in order; `null`: not typeset. */
    fun typeset(math: List<MathSource>): List<String?>
}

/**
 * Typesets with the bundled KaTeX in an offscreen page of `editor-preview`; what is not done within [timeout] is
 * missing: the formulas are not typeset.
 */
internal class WebViewMathTypesetter(
    private val timeout: Duration = Duration.ofSeconds(60),
) : MathTypesetter {
    override fun typeset(math: List<MathSource>): List<String?> {
        if (math.isEmpty()) return emptyList()
        val input = mapper.writeValueAsString(math.map { mapOf("tex" to it.tex, "display" to it.display) })
        val run = runOffscreen(listOf(MathAssets.KATEX), DRIVER, input, timeout, "${math.size} formulas for an export")
        return typesetFormulas(math.size, run.messages.firstOrNull())
    }

    private companion object {
        // Typesets each formula of the input and emits them all as a JSON array of KaTeX's HTML (null: not typeset).
        const val DRIVER =
            """
async function sluideOffscreenRun() {
    var math = JSON.parse(sluideOffscreen.input()).map(function (formula) {
        try {
            return katex.renderToString(formula.tex, {
                displayMode: formula.display, throwOnError: false, trust: false
            });
        } catch (error) {
            return null;
        }
    });
    sluideOffscreen.emit(JSON.stringify(math));
}
"""
    }
}

/** The [count] typeset formulas from the driver's [message] (a JSON array, `null` if none came); gaps are `null`. */
internal fun typesetFormulas(
    count: Int,
    message: String?,
): List<String?> {
    val typeset =
        try {
            message?.let { json -> mapper.readTree(json).values().map { if (it.isString) it.asString() else null } }
        } catch (_: JacksonException) {
            null
        }
    return List(count) { typeset?.getOrNull(it) }
}
