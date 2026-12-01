package dev.sluide.editors.jsonyaml.sources

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.SourceCompletion
import dev.sluide.editors.intelligence.SourceCompletions
import dev.sluide.editors.jsonyaml.schema.SCHEMA_TEXT_LIMIT
import dev.sluide.jsonyaml.YamlAnchor
import dev.sluide.jsonyaml.YamlAnchors
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.Node
import javafx.scene.control.MenuItem
import javafx.util.Subscription
import java.lang.management.ManagementFactory
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The anchors after `*` against the schema's answer elsewhere. */
class YamlCompletionSourceTest {
    private class Editor(
        file: Path,
        override val text: String,
    ) : ExtensibleCodeEditor {
        override val file = SimpleObjectProperty(file)
        override val lineCount: Int get() = 1

        override fun lineText(line: Int) = text

        override val shownLines: IntRange get() = IntRange.EMPTY

        override fun onShownLinesChanged(action: () -> Unit) = Subscription.EMPTY

        override fun addContextMenuItems(items: (EditorMenuTarget) -> List<MenuItem>) {}

        override fun addGutterColumn(
            width: Double,
            column: (paragraph: Int) -> Node?,
        ) {}

        override fun refreshGutter() {}
    }

    private val path = Path.of("/p/compose.yaml")
    private val schemaItem = SourceCompletion("from-schema")
    private val schemaAnswer = SourceCompletions(7, listOf(schemaItem))

    private val source = YamlCompletionSource { _, _, _, _ -> schemaAnswer }

    // Only a guard against a future that never completes, not a time limit: the 5 MiB cases take 3-4 s here (SnakeYAML
    // indexes a 5 MiB token in about 1 s, the alias place rescans the text before the caret) and over 10 s on CI
    // runners (the macOS runner took 15.5 s for the 1.4 s allocation test below).
    private fun complete(
        text: String,
        caret: Int,
        completion: YamlCompletionSource = source,
    ): SourceCompletions = completion.complete(Editor(path, text), caret).get(60, TimeUnit.SECONDS)

    @Test
    fun `after a star the anchors above are offered with the first line of their value as detail`() {
        val text = "a: &base\n  x: 1\n  y: 2\nb: &num 5\nc: *ba"

        val answer = complete(text, text.length)

        assertEquals(text.length - 2, answer.anchor)
        assertEquals(
            listOf(
                SourceCompletion("base", "base", "x: 1", null, text.length),
                SourceCompletion("num", "num", "5", null, text.length),
            ),
            answer.items,
        )
    }

    @Test
    fun `the replace end is the end of the name behind the caret`() {
        val text = "a: &base 1\nc: *baXYZ\n"
        val caret = text.indexOf("*ba") + 3

        val answer = complete(text, caret)

        assertEquals(text.indexOf("XYZ") + 3, answer.items.single().replaceEnd)
    }

    @Test
    fun `a long first line is cut at sixty characters with an ellipsis`() {
        val text = "a: &base ${"v".repeat(61)}\nc: *"

        val detail = complete(text, text.length).items.single().detail

        assertEquals("v".repeat(60) + "…", detail)
    }

    @Test
    fun `a first line of exactly sixty characters is whole, and a blank first line is skipped`() {
        val text = "a: &base ${"v".repeat(60)}\nb: &m |\n\n  text\nc: *"

        val details = complete(text, text.length).items.map { it.detail }

        assertEquals(listOf("v".repeat(60), "|"), details)
    }

    @Test
    fun `an anchor without a value has no detail text`() {
        val text = "a: &base\nc: *"

        assertNull(complete(text, text.length).items.single().detail)
    }

    @Test
    fun `elsewhere the schema answers`() {
        val text = "a: &base 1\nc: na"

        assertEquals(schemaAnswer, complete(text, text.length))
    }

    @Test
    fun `the schema is asked with the file, the text and the caret`() {
        var asked: List<Any> = emptyList()
        val completion = YamlCompletionSource { f, t, c, _ -> schemaAnswer.also { asked = listOf(f, t, c) } }

        complete("k: v", 4, completion)

        assertEquals(listOf<Any>(path, "k: v", 4), asked)
    }

    @Test
    fun `a text over the limit goes to the schema even after a star`() {
        val text = "a: &base 1\nc: *" + "#".repeat(SCHEMA_TEXT_LIMIT)

        assertEquals(schemaAnswer, complete(text, text.indexOf("*") + 1))
    }

    @Test
    fun `a failure answers with no items`() {
        val failing = YamlCompletionSource { _, _, _, _ -> error("boom") }

        assertEquals(SourceCompletions(4, emptyList()), complete("k: v", 4, failing))
    }

    @Test
    fun `a failing index answers with no items after a star`() {
        val failing =
            YamlCompletionSource(
                YamlAnchorIndexCache {
                    _,
                    _,
                    ->
                    error("boom")
                },
            ) { _, _, _, _ -> schemaAnswer }

        assertEquals(SourceCompletions(4, emptyList()), complete("c: *", 4, failing))
    }

    @Test
    fun `a text of exactly the limit still offers the anchors, and the index is not asked to stop`() {
        val head = "a: &base 1\nc: *"
        val text = head + "#".repeat(SCHEMA_TEXT_LIMIT - head.length)
        var stopped = true
        val completion =
            YamlCompletionSource(
                YamlAnchorIndexCache { t, cancelled ->
                    stopped = cancelled()
                    YamlAnchors.index(t, cancelled)
                },
            ) { _, _, _, _ -> schemaAnswer }

        // the caret is right after the star; the `#`s behind it are name characters, a 5 MiB name
        val answer = complete(text, head.length, completion)

        assertEquals(listOf("base"), answer.items.map { it.label })
        assertFalse(stopped)
    }

    @Test
    fun `a stopped index goes to the schema`() {
        val stopped = YamlCompletionSource(YamlAnchorIndexCache { _, _ -> null }) { _, _, _, _ -> schemaAnswer }

        assertEquals(schemaAnswer, complete("c: *", 4, stopped))
    }

    @Test
    fun `a completion where no star precedes the caret never indexes`() {
        var indexed = 0
        val counting =
            YamlCompletionSource(
                YamlAnchorIndexCache {
                    t,
                    c,
                    ->
                    YamlAnchors.index(t, c).also { indexed++ }
                },
            ) { _, _, _, _ ->
                schemaAnswer
            }

        complete("a: &x 1\nb: na", 13, counting)
        complete("a: &x 1\nb: *x \n", 14, counting)
        complete("a: &x 1\nb: 2*", 12, counting)
        complete("a: &x 1\nb: *a\u0000b", 15, counting)
        complete("a: &x 1\nb: *x", 99, counting)
        assertEquals(0, indexed)

        complete("a: &x 1\nb: *x", 13, counting)
        assertEquals(1, indexed)
    }

    @Test
    fun `a name that reaches the start of the text and a caret at its start go to the schema`() {
        assertEquals(schemaAnswer, complete("ab", 2))
        assertEquals(schemaAnswer, complete("ab", 0))
        assertEquals(schemaAnswer, complete("*", 0))
        assertEquals(schemaAnswer, complete("ab*", 99))
    }

    @Test
    fun `a star inside a plain scalar offers no anchors`() {
        val text = "a: &x 1\nb: ab*"

        assertEquals(schemaAnswer, complete(text, text.length))
    }

    @Test
    fun `the project folder is read on the calling thread and passed to the schema`() {
        var readOn: Thread? = null
        var passed: Path? = null
        val completion =
            YamlCompletionSource(
                projectFolder = {
                    readOn = Thread.currentThread()
                    Path.of("/proj")
                },
            ) { _, _, _, root -> schemaAnswer.also { passed = root } }

        complete("k: v", 4, completion)

        assertSame(Thread.currentThread(), readOn)
        assertEquals(Path.of("/proj"), passed)
    }

    @Test
    fun `the star triggers the completion besides the dot`() {
        assertEquals(listOf(".", "*"), source.triggerCharacters)
    }

    private fun detailOf(
        text: String,
        name: String = "d",
    ): String? {
        val index = checkNotNull(YamlAnchors.index(text) { false })
        return anchorDetail(text, index.anchors.first { it.name == name })
    }

    @Test
    fun `the detail of an anchor over a large body allocates next to nothing`() {
        val text = "k: &d ${"v".repeat(60)} ${"w".repeat(4_000_000)}\nuse: 1\n"
        val index = checkNotNull(YamlAnchors.index(text) { false })
        val anchor = index.anchors.single()
        val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val id = Thread.currentThread().threadId()

        val before = threads.getThreadAllocatedBytes(id)
        val detail = anchorDetail(text, anchor)
        val allocated = threads.getThreadAllocatedBytes(id) - before

        assertEquals("v".repeat(60) + "…", detail)
        assertTrue(allocated < 10_000, "allocated $allocated bytes")
    }

    @Test
    fun `a completion over nested anchors around a large body gives each its detail`() {
        val names = (1..50).map { "a$it" }
        val open = names.joinToString("") { "[&$it " }
        val text = "k: $open${"w".repeat(4_000_000)}${"]".repeat(50)}\nuse: *"
        val answer = complete(text, text.length)

        assertEquals(names, answer.items.map { it.label })
        val inner = "[" + names.drop(1).joinToString(" [") { "&$it" }
        assertEquals(inner.take(60) + "…", answer.items.first().detail)
    }

    @Test
    fun `the detail of an outer anchor is its first line, of an inner one its own`() {
        val text = "a: &d\n  x: 1\n  y: &inner 2\n"

        assertEquals("x: 1", detailOf(text))
        assertEquals("2", detailOf(text, "inner"))
    }

    @Test
    fun `the detail is the first line trimmed, whatever the line break`() {
        val cases =
            mapOf(
                "k: &d   spaced   \n" to "spaced",
                "k: &d\r\n  crlf\r\n" to "crlf",
                "k: &d\r  cr\r" to "cr",
                "k: &d |\n  text\n" to "|",
            )

        for ((text, expected) in cases) assertEquals(expected, detailOf(text), text)
    }

    @Test
    fun `the detail ends with the node, not with the line, and a node of lone carriage returns stops at the first`() {
        assertEquals("[1, 2]", detailOf("k: [&d [1, 2], 3]\nuse: *d\n"))
        assertEquals("x: 1", detailOf("a: &d\r  x: 1\r  y: 2\r"))
    }

    @Test
    fun `trailing spaces and tabs of the first line are not in the detail`() {
        assertEquals("x: 1", detailOf("a: &d\n  x: 1   \n  y: 2\n"))
        assertEquals("x: 1", detailOf("a: &d\n  x: 1 \t \n  y: 2\n"))
    }

    @Test
    fun `an anchor the index did not reach, with only spaces after its name, has no detail`() {
        val text = "- a\nk: &x   \nb: *"

        // as YamlAnchors.unparsed makes it: the node ends with its line, so the spaces are inside the limit
        assertNull(anchorDetail(text, YamlAnchor("x", 8, 9, 7, 12, 0)))
        assertNull(complete(text, text.length).items.single().detail)
    }

    @Test
    fun `an anchor without a value has no detail`() {
        assertNull(detailOf("k: &d\nuse: *d\n"))
    }

    @Test
    fun `a first line of exactly sixty characters is whole, of sixty one is cut`() {
        assertEquals("v".repeat(60), detailOf("k: &d ${"v".repeat(60)}\n"))
        assertEquals("v".repeat(60) + "…", detailOf("k: &d ${"v".repeat(61)}\n"))
    }
}
