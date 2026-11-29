package dev.sluide.jsonyaml

import org.yaml.snakeyaml.events.AliasEvent
import org.yaml.snakeyaml.events.CollectionEndEvent
import org.yaml.snakeyaml.events.CollectionStartEvent
import org.yaml.snakeyaml.events.DocumentStartEvent
import org.yaml.snakeyaml.events.Event
import org.yaml.snakeyaml.events.ScalarEvent
import org.yaml.snakeyaml.parser.ParserImpl
import org.yaml.snakeyaml.reader.StreamReader
import org.yaml.snakeyaml.scanner.Scanner
import org.yaml.snakeyaml.scanner.ScannerImpl
import org.yaml.snakeyaml.tokens.AnchorToken
import org.yaml.snakeyaml.tokens.Token
import java.io.StringReader

/**
 * Reads the events of [text] from its own [parser] and collects the anchors and aliases of [YamlAnchorIndex]. The
 * scanner is wrapped to see the anchor token behind each event: an event's start mark is at its first property (an
 * anchor or a tag), so the name's span comes from the token. Feed every event of [parser] to [accept], one at a time.
 */
internal class YamlAnchorWalk(
    private val text: String,
    private val offsets: YamlOffsets,
) {
    /** Passes tokens on and keeps the last anchor token taken: the parser takes it just before the node's event. */
    private class Recorder(
        private val inner: Scanner,
    ) : Scanner {
        lateinit var lastAnchor: AnchorToken

        override fun checkToken(vararg choices: Token.ID): Boolean = inner.checkToken(*choices)

        override fun peekToken(): Token = inner.peekToken()

        override fun getToken(): Token {
            val token = inner.getToken()
            if (token is AnchorToken) lastAnchor = token
            return token
        }

        override fun resetDocumentIndex() = inner.resetDocumentIndex()
    }

    /** An open collection: its anchor (an index, or -1) and whether it is a flow collection. */
    private class Open(
        val anchor: Int,
        val flow: Boolean,
    )

    private val recorder = Recorder(ScannerImpl(StreamReader(StringReader(text)), YamlChecks.options()))

    val parser = ParserImpl(recorder)

    private val anchors = ArrayList<YamlAnchor>()
    private val aliases = ArrayList<YamlAliasRef>()
    private val open = ArrayList<Open>()

    /** The latest anchor of each name in the current document. */
    private val bound = HashMap<String, Int>()
    private var document = -1

    /** Where the last node ended, which is where a block collection ends. */
    private var lastEnd = 0

    /** False when the walk must stop (the depth limit). */
    fun accept(event: Event): Boolean {
        when (event) {
            is DocumentStartEvent -> {
                bound.clear()
                document++
            }

            is AliasEvent -> {
                val start = offsets.offset(event.startMark)
                val end = offsets.offset(event.endMark)
                lastEnd = end
                aliases.add(YamlAliasRef(event.anchor, start + 1, end, bound[event.anchor], document))
            }

            is ScalarEvent -> {
                val start = offsets.offset(event.startMark)
                var end = offsets.offset(event.endMark)
                // a block scalar's end mark is behind its trailing line breaks
                while (end > start && text[end - 1].isWhitespace()) end--
                // the empty value of a `? key` has its marks at the next token: it does not extend the node
                // (an empty scalar always has a `?`, `:`, `-` or `---` before it, so start is above 0)
                if (end > start || !text[start - 1].isWhitespace()) lastEnd = end
                if (event.anchor != null) define(event.anchor, start, end)
            }

            is CollectionStartEvent -> {
                if (open.size >= YamlChecks.MAX_DEPTH) return false
                val anchor = event.anchor?.let { define(it, offsets.offset(event.startMark), -1) } ?: -1
                open.add(Open(anchor, event.isFlow))
            }

            is CollectionEndEvent -> {
                val frame = open.removeAt(open.lastIndex)
                if (frame.flow) lastEnd = offsets.offset(event.endMark)
                if (frame.anchor >= 0) close(frame.anchor, lastEnd)
            }

            else -> {}
        }
        return true
    }

    /** The index of what was read; collections an error left open end where the last node did. */
    fun result(complete: Boolean): YamlAnchorIndex {
        for (frame in open) if (frame.anchor >= 0) close(frame.anchor, lastEnd)
        return YamlAnchorIndex(anchors, aliases, complete)
    }

    private fun define(
        name: String,
        nodeStart: Int,
        nodeEnd: Int,
    ): Int {
        val nameEnd = offsets.offset(recorder.lastAnchor.endMark)
        val anchor = YamlAnchor(name, nameEnd - name.length, nameEnd, nodeStart, maxOf(nodeEnd, nameEnd), document)
        anchors.add(anchor)
        bound[name] = anchors.lastIndex
        return anchors.lastIndex
    }

    private fun close(
        anchor: Int,
        end: Int,
    ) {
        val old = anchors[anchor]
        anchors[anchor] = old.copy(nodeEnd = maxOf(end, old.nameEnd))
    }
}
