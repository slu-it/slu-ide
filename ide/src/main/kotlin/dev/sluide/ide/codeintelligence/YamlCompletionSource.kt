package dev.sluide.ide.codeintelligence

import dev.sluide.codeintelligence.CompletionSource
import dev.sluide.codeintelligence.SourceCompletion
import dev.sluide.codeintelligence.SourceCompletions
import dev.sluide.fileviewers.ExtensibleCodeEditor
import dev.sluide.jsonyaml.YamlAnchor
import dev.sluide.jsonyaml.YamlAnchors
import java.nio.file.Path
import java.util.concurrent.CompletableFuture

private const val DETAIL_LIMIT = 60

/**
 * The completion of YAML editors: the anchors in reach after `*` (typed, or Ctrl+Space in a started alias name),
 * otherwise what [schema] answers for the file, text, caret and project folder. Reads the text, caret and project
 * folder on the FX thread, where it is called; the answer comes from a virtual thread and the future always
 * completes normally, with no items on any failure.
 */
internal class YamlCompletionSource(
    private val indexes: YamlAnchorIndexCache = YamlAnchorIndexCache(),
    private val projectFolder: () -> Path? = { null },
    private val schema: (Path, String, Int, Path?) -> SourceCompletions,
) : CompletionSource {
    override val triggerCharacters: List<String> get() = super.triggerCharacters + "*"

    override fun complete(
        editor: ExtensibleCodeEditor,
        caret: Int,
    ): CompletableFuture<SourceCompletions> {
        val file = editor.file.value
        val text = editor.text
        val root = projectFolder()
        val future = CompletableFuture<SourceCompletions>()
        Thread.startVirtualThread {
            val answer =
                try {
                    aliases(text, caret) ?: schema(file, text, caret, root)
                } catch (_: Throwable) {
                    SourceCompletions(caret, emptyList())
                }
            future.complete(answer)
        }
        return future
    }

    private fun aliases(
        text: String,
        caret: Int,
    ): SourceCompletions? {
        if (text.length > SCHEMA_TEXT_LIMIT || !afterStar(text, caret)) return null
        val index = indexes.get(text) { false } ?: return null
        val place = YamlAnchors.aliasPlace(text, caret, index) ?: return null
        val items =
            place.anchors.map {
                SourceCompletion(it.name, it.name, anchorDetail(text, it), null, place.replaceEnd)
            }
        return SourceCompletions(place.replaceStart, items)
    }

    /** Whether [caret] is right after `*` and the name characters typed behind it: the only place an alias is started. */
    private fun afterStar(
        text: String,
        caret: Int,
    ): Boolean {
        if (caret > text.length) return false
        var i = caret
        while (i > 0 && YamlAnchors.isNameChar(text[i - 1])) i--
        return i > 0 && text[i - 1] == '*'
    }
}

/**
 * The first line of the node [anchor] names, for the popup: trimmed, at most 60 characters then `…`. It reads the text
 * in place, so a node of megabytes costs nothing.
 */
internal fun anchorDetail(
    text: String,
    anchor: YamlAnchor,
): String? {
    val limit = minOf(anchor.nodeEnd, text.length)
    var start = anchor.nameEnd
    while (start < limit && text[start] in " \t\r\n") start++
    var end = start
    while (end < limit && text[end] != '\n' && text[end] != '\r') end++
    while (end > start && text[end - 1] in " \t") end--
    if (end == start) return null
    val tooLong = end - start > DETAIL_LIMIT
    return if (tooLong) text.substring(start, start + DETAIL_LIMIT) + "…" else text.substring(start, end)
}
