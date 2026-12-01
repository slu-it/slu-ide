package dev.sluide.editors.core

import org.springframework.stereotype.Component
import dev.sluide.editors.core.highlight.fenceLanguage as fenceLanguageOf

/**
 * One language's highlighter; [ids] lower-case, the first is the canonical name, the rest aliases (fence infos,
 * extensions).
 */
data class LanguageHighlighter(
    val ids: Set<String>,
    val highlighter: SyntaxHighlighter,
)

/** The highlighters one module contributes; one Spring bean per module, found by [SyntaxHighlighters]. */
fun interface LanguageHighlighters {
    fun languages(): List<LanguageHighlighter>
}

/**
 * All highlighters by language id: the lookup for code that highlights a language it knows only by name, such as a
 * Markdown code fence's. Code that highlights a file uses [FileViewers.highlighterFor] instead.
 * An id contributed twice, by two modules or by one, fails the construction.
 */
@Component
class SyntaxHighlighters(
    sets: List<LanguageHighlighters>,
) {
    private val byId: Map<String, SyntaxHighlighter> =
        buildMap {
            val owners = mutableMapOf<String, String>()
            for (set in sets) {
                val owner = set.javaClass.name
                for (language in set.languages()) {
                    for (id in language.ids.map { it.lowercase() }) {
                        owners.put(id, owner)?.let { error("language \"$id\" of both $it and $owner") }
                        put(id, language.highlighter)
                    }
                }
            }
        }

    /** Every language id and alias, lower case: for diagnostics and tests, not for picking a highlighter. */
    val ids: Set<String> get() = byId.keys

    /**
     * The highlighter of the language with this [id] or alias, in any case, or `null` if there is none; the same
     * shared instance on every call.
     */
    fun forLanguage(id: String): SyntaxHighlighter? = byId[id.lowercase()]

    /**
     * The language of a code fence's [info] string (` ```ts title="x" ` gives `ts`), lower case, for [forLanguage];
     * empty if there is none. The same as the top-level [dev.sluide.editors.core.fenceLanguage], which needs no
     * registry.
     */
    fun fenceLanguage(info: String): String = fenceLanguageOf(info)
}

/**
 * The language of a code fence's [info] string (` ```ts title="x" ` gives `ts`), lower case, for
 * [SyntaxHighlighters.forLanguage]; empty if there is none.
 */
fun fenceLanguage(info: String): String = fenceLanguageOf(info)
