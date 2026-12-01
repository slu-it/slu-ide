package dev.sluide.editors.intelligence.sourcesymbols

/**
 * What the Shortcut+hover link of an editor with a symbol source underlines (ADR 0201): the name of the symbol under
 * the mouse while it has a definition. The source answers off the FX thread, so [linkAt] answers from the last answer
 * that covers the offset and otherwise asks the source ([SymbolEditor], one question at a time) and answers nothing
 * until [changed] tells that an answer came. An answer is of the text it was asked on only. FX thread.
 */
internal class SymbolLinks(
    private val symbols: SymbolEditor,
    private val changed: () -> Unit,
) : AutoCloseable {
    /** The source's last answer: for [offset] of the text at [version], the name to underline ([link]) if any. */
    private class Answer(
        val version: Int,
        val offset: Int,
        val link: IntRange?,
    )

    private var answer: Answer? = null

    /** The question on its way and the version of the text it is of; a change of the text drops it. */
    private var asking: AutoCloseable? = null
    private var askedVersion = -1

    /** The name to underline at [offset], `start until end`; `null` for none, or while the source is asked. */
    fun linkAt(offset: Int): IntRange? {
        val version = symbols.version
        val known = answer?.takeIf { it.version == version }
        val link = known?.link
        if (link != null && offset in link) return link
        if (known?.offset == offset) return null
        if (asking == null || askedVersion != version) {
            askedVersion = version
            asking =
                symbols.ask(offset) { _, symbol ->
                    asking = null
                    val name = symbol?.takeIf { it.definition != null }?.nameRange
                    answer = Answer(version, offset, name?.let { it.start until it.end })
                    changed()
                }
        }
        return null
    }

    /** Drops the question on its way. */
    override fun close() {
        asking?.close()
    }
}
