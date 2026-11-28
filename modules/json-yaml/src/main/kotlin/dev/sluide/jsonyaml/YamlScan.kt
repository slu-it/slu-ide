package dev.sluide.jsonyaml

import org.yaml.snakeyaml.DumperOptions.ScalarStyle
import org.yaml.snakeyaml.error.YAMLException
import org.yaml.snakeyaml.events.AliasEvent
import org.yaml.snakeyaml.events.CollectionEndEvent
import org.yaml.snakeyaml.events.CollectionStartEvent
import org.yaml.snakeyaml.events.DocumentEndEvent
import org.yaml.snakeyaml.events.DocumentStartEvent
import org.yaml.snakeyaml.events.MappingStartEvent
import org.yaml.snakeyaml.events.ScalarEvent
import org.yaml.snakeyaml.parser.ParserImpl
import org.yaml.snakeyaml.reader.StreamReader
import org.yaml.snakeyaml.scanner.Scanner
import org.yaml.snakeyaml.scanner.ScannerImpl
import org.yaml.snakeyaml.tokens.Token
import java.io.StringReader

/** The event kinds of a [YamlScan] and the bits of its `flags`. */
internal object YamlEv {
    const val DOC_START = 0
    const val DOC_END = 1
    const val SCALAR = 2
    const val ALIAS = 3
    const val MAP = 4
    const val SEQ = 5

    /** The end of a collection. */
    const val END = 6

    /** A flow collection (start and end events). */
    const val FLOW = 1

    /** A literal or folded scalar. */
    const val BLOCK_SCALAR = 2

    /** A `---` document start. */
    const val EXPLICIT = 4
}

/**
 * The events of a YAML text with UTF-16 offsets, and the offsets of the structural tokens SnakeYAML's events do not
 * show: dashes, the colons after keys and explicit `?` keys. For every event `start` and `end` are its marks; the
 * `content` is where the node itself begins after its anchor and tag (a scalar's first character or header, a flow
 * collection's bracket, a block collection's first key or dash).
 */
internal class YamlScan(
    val text: String,
) {
    val lines = YamlLines(text)
    val kind = YamlInts()
    val start = YamlInts()
    val end = YamlInts()
    val content = YamlInts()
    val flags = YamlInts()
    val dashes = YamlInts()
    val colons = YamlInts()
    val questions = YamlInts()
    val fingerprint = YamlFingerprint(text)

    /** Whether most block sequences under a key have their dash at the key's column. */
    var compactDashes = false

    fun add(
        kind: Int,
        start: Int,
        end: Int,
        content: Int,
        flags: Int,
    ) {
        this.kind.add(kind)
        this.start.add(start)
        this.end.add(end)
        this.content.add(content)
        this.flags.add(flags)
    }
}

internal sealed interface YamlScanResult {
    class Ok(
        val scan: YamlScan,
    ) : YamlScanResult

    class SyntaxError(
        val offset: Int,
    ) : YamlScanResult

    data object TooDeep : YamlScanResult

    data object Cancelled : YamlScanResult
}

/** Parses a text into a [YamlScan]. */
internal object YamlScanner {
    private const val CANCEL_INTERVAL = 1024

    /** Passes tokens on and notes the offsets of the ones the events leave out. */
    private class Recorder(
        private val inner: Scanner,
        private val offsets: YamlOffsets,
        private val scan: YamlScan,
    ) : Scanner {
        var scalars = 0
        var lastScalarStart = 0

        override fun checkToken(vararg choices: Token.ID): Boolean = inner.checkToken(*choices)

        override fun peekToken(): Token = inner.peekToken()

        override fun getToken(): Token {
            val token = inner.getToken()
            when (token.tokenId) {
                Token.ID.BlockEntry -> {
                    scan.dashes.add(offsets.offset(token.startMark))
                }

                Token.ID.Value -> {
                    scan.colons.add(offsets.offset(token.startMark))
                }

                Token.ID.Key -> {
                    if (token.endMark.index > token.startMark.index) {
                        scan.questions.add(offsets.offset(token.startMark))
                    }
                }

                Token.ID.Scalar -> {
                    scalars++
                    lastScalarStart = offsets.offset(token.startMark)
                }

                else -> {}
            }
            return token
        }

        override fun resetDocumentIndex() = inner.resetDocumentIndex()
    }

    /** A collection that is open while scanning: block mappings remember their column for the dash style count. */
    private class Frame(
        val mapping: Boolean,
        val flow: Boolean,
        val column: Int,
    ) {
        var expectKey = true
    }

    fun scan(
        text: String,
        cancelled: () -> Boolean,
    ): YamlScanResult {
        val scan = YamlScan(text)
        val offsets = YamlOffsets(text)
        val options = YamlChecks.options()
        val recorder = Recorder(ScannerImpl(StreamReader(StringReader(text)), options), offsets, scan)
        val parser = ParserImpl(recorder)
        val frames = ArrayList<Frame>()
        var compact = 0
        var indented = 0
        var seenScalars = 0
        try {
            var events = 0
            while (true) {
                val event = parser.event ?: break
                if (++events % CANCEL_INTERVAL == 0 && cancelled()) return YamlScanResult.Cancelled
                val start = offsets.offset(event.startMark)
                val end = offsets.offset(event.endMark)
                scan.fingerprint.add(event, start, end)
                when (event) {
                    is DocumentStartEvent -> {
                        frames.clear()
                        scan.add(YamlEv.DOC_START, start, end, start, if (event.explicit) YamlEv.EXPLICIT else 0)
                    }

                    is DocumentEndEvent -> {
                        scan.add(YamlEv.DOC_END, start, end, start, 0)
                    }

                    is AliasEvent -> {
                        advance(frames)
                        scan.add(YamlEv.ALIAS, start, end, start, 0)
                    }

                    is ScalarEvent -> {
                        advance(frames)
                        val block = event.scalarStyle == ScalarStyle.LITERAL || event.scalarStyle == ScalarStyle.FOLDED
                        // a scalar with a token has its content after the anchor and tag
                        val content = if (recorder.scalars > seenScalars) recorder.lastScalarStart else start
                        seenScalars = recorder.scalars
                        scan.add(YamlEv.SCALAR, start, end, content, if (block) YamlEv.BLOCK_SCALAR else 0)
                    }

                    is CollectionStartEvent -> {
                        if (frames.size >= YamlChecks.MAX_DEPTH) return YamlScanResult.TooDeep
                        val role = advance(frames)
                        val mapping = event is MappingStartEvent
                        val flow = event.isFlow
                        val content =
                            when {
                                flow -> end - 1
                                mapping -> end
                                end < text.length && text[end] == '-' -> end
                                else -> end - 1
                            }
                        if (!flow && !mapping && role != null && role.mapping && !role.expectedKey) {
                            val dash = scan.lines.column(content)
                            if (dash == role.column) {
                                compact++
                            } else if (dash > role.column) {
                                indented++
                            }
                        }
                        frames.add(Frame(mapping, flow, if (flow) 0 else scan.lines.column(content)))
                        scan.add(
                            if (mapping) YamlEv.MAP else YamlEv.SEQ,
                            start,
                            end,
                            content,
                            if (flow) YamlEv.FLOW else 0,
                        )
                    }

                    is CollectionEndEvent -> {
                        val flow = frames.removeLastOrNull()?.flow == true
                        scan.add(YamlEv.END, start, end, start, if (flow) YamlEv.FLOW else 0)
                    }

                    else -> {}
                }
            }
        } catch (e: YAMLException) {
            return YamlScanResult.SyntaxError(yamlProblem(e, offsets, text.length).offset)
        }
        scan.compactDashes = compact > indented
        return YamlScanResult.Ok(scan)
    }

    /** What [advance] tells about the parent of a node that starts. */
    private class Parent(
        val mapping: Boolean,
        val column: Int,
        val expectedKey: Boolean,
    )

    /** Notes that a node starts in the innermost collection; returns that collection, or null at the root. */
    private fun advance(frames: ArrayList<Frame>): Parent? {
        val frame = frames.lastOrNull() ?: return null
        val parent = Parent(frame.mapping, frame.column, frame.expectKey)
        if (frame.mapping) frame.expectKey = !frame.expectKey
        return parent
    }
}
