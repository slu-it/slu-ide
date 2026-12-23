package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.asciidoc.engine.FakeAsciidocConversions
import dev.sluide.editors.asciidoc.engine.FakeAsciidocConversions.Companion.result
import dev.sluide.editors.preview.FakeFenceRenderer
import dev.sluide.editors.preview.Heading
import dev.sluide.editors.preview.LiveUpdate
import dev.sluide.editors.preview.TaskBox
import dev.sluide.filewatcher.FileWatcher
import org.jsoup.Jsoup
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class AsciidocPreviewTest {
    @TempDir
    lateinit var dir: Path

    private val engine = FakeAsciidocConversions(onFxThread = { false })

    private val fences = FakeFenceRenderer()

    /** The watches the preview made, by folder, and the ones it closed. */
    private val watched = mutableListOf<Path>()
    private val closed = mutableListOf<Path>()
    private val listeners = mutableMapOf<Path, (List<Path>) -> Unit>()

    /** What the preview hands to the FX thread, run by [runPending]. */
    private val pending = mutableListOf<Runnable>()

    private var rerenders = 0

    private val preview =
        AsciidocPreview(
            engine,
            fences.registry(),
            { null },
            { folder, listener ->
                watched.add(folder)
                listeners[folder] = listener
                AutoCloseable { closed.add(folder) }
            },
            pending::add,
        )

    private fun runPending() {
        while (pending.isNotEmpty()) pending.removeAt(0).run()
    }

    private fun attach() = preview.attach({ rerenders++ }) { null }

    private fun build(text: String = "Text") = preview.build(text, dir.resolve("doc.adoc"), true, dir, null)

    private fun paragraphs(html: String) = Jsoup.parse(html).select("p").map { it.text() }

    @Test
    fun `the preview declares that it maximizes figures`() {
        assertTrue(preview.maximizesFigures)
    }

    @Test
    fun `the export is HTML, and resolves in the root of the last build, else beside the file`() {
        engine.becomeReady()
        val export = preview.exports.single()
        assertEquals("HTML", export.label)
        val file = dir.resolve("a/doc.adoc")

        export.write(file, "Text", dir.resolve("first.html"))
        assertEquals(dir.resolve("a"), engine.calls.last().root, "no build yet")

        preview.build("Text", file, true, dir, null)
        export.write(file, "Text", dir.resolve("second.html"))
        assertEquals(dir, engine.calls.last().root, "the root of the preview's build")
        assertEquals(file, engine.calls.last().file)
    }

    @Test
    fun `its task boxes are the checklist boxes of the source`() {
        assertTrue(preview.togglesTasks)
        assertEquals(TaskBox(2, 5, false), preview.taskBox("* [ ] a", 0))
        assertNull(preview.taskBox("* a", 0))
    }

    @Test
    fun `it updates live by morphing, scrolls, jumps and has an outline, all from a root`() {
        assertEquals(LiveUpdate.MORPH, preview.liveUpdate)
        assertEquals(10.0 to 0.57, preview.liveCost.baseMillis to preview.liveCost.millisPer1000Chars)
        assertTrue(preview.syncsScroll && preview.jumpsToSource && preview.hasOutline && preview.usesRoot)
        assertFalse(preview.mirrorsHighlights)
        assertEquals(listOf(Heading(2, "Part", 1)), preview.outline("\n== Part\n"))
        assertEquals("STEM formulas are shown as source text", preview.limitation("stem:[x]"))
    }

    @Test
    fun `attaching starts the engine`() {
        assertEquals(0, engine.starts, "not the viewer's preview that never shows")

        attach()

        assertEquals(1, engine.starts)
    }

    @Test
    fun `a ready engine converts the text of the file within the root`() {
        engine.becomeReady()
        attach()

        val page = build("Hello")

        assertEquals(listOf("Hello"), paragraphs(page.html))
        val call = engine.calls.single()
        assertEquals(Triple("Hello", dir.resolve("doc.adoc"), dir), Triple(call.text, call.file, call.root))
    }

    @Test
    fun `while the engine starts, the page says so and the preview renders again once when it is ready`() {
        attach()
        val starting = build()
        build()
        build()

        assertEquals(listOf("Starting Asciidoctor…"), paragraphs(starting.html))
        engine.becomeReady()
        assertEquals(1, rerenders, "one rerender for all the builds that waited")
        assertNotEquals(build().frame, starting.frame, "the document's page loads whole")
    }

    @Test
    fun `a failed start renders again and shows its cause`() {
        attach()
        build()
        engine.failStart(IllegalStateException("no JRuby"))

        val page = build()

        assertEquals(listOf("Asciidoctor could not start: no JRuby"), paragraphs(page.html))
        assertEquals(1, rerenders)
    }

    @Test
    fun `a closed engine is shown with its own message`() {
        engine.becomeReady()
        engine.answer = { _, _, _ -> throw IllegalStateException("Asciidoctor is closed") }
        attach()

        assertEquals(listOf("Asciidoctor could not start: Asciidoctor is closed"), paragraphs(build().html))
    }

    @Test
    fun `a drawing that arrives renders again`() {
        attach()

        fences.sessions.single().rerender()

        assertEquals(1, rerenders)
    }

    @Test
    fun `a detached preview ignores the engine becoming ready`() {
        attach()
        build()

        preview.detach()
        engine.becomeReady()

        assertEquals(0, rerenders)
    }

    @Test
    fun `the included files' folders are watched on the FX thread, and a change renders again`() {
        val part = dir.resolve("parts/part.adoc").apply { parent.createDirectories() }
        engine.becomeReady()
        engine.answer = { text, _, _ -> result("<p>$text</p>", included = setOf(part)) }
        attach()

        build()
        assertEquals(emptyList(), watched, "not on the build thread")
        runPending()

        assertEquals(listOf(part.parent), watched)
        listeners.getValue(part.parent)(listOf(part))
        assertEquals(1, rerenders)
    }

    @Test
    fun `a folder that reports itself is subscribed again while it exists and released once gone`() {
        val part = dir.toRealPath().resolve("parts/part.adoc").apply { parent.createDirectories() }
        engine.becomeReady()
        engine.answer = { _, _, _ -> result("<p>x</p>", included = setOf(part)) }
        attach()
        build()
        runPending()

        listeners.getValue(part.parent)(listOf(part.parent))
        assertEquals(listOf(part.parent, part.parent), watched, "lost events")
        part.parent.deleteExisting()
        listeners.getValue(part.parent)(listOf(part.parent))

        assertEquals(listOf(part.parent, part.parent), watched)
        assertEquals(listOf(part.parent, part.parent), closed)
        assertEquals(2, rerenders)
    }

    @Test
    fun `a root behind a link is compared by its real path`() {
        val real = dir.resolve("real").createDirectories().toRealPath()
        val link = Files.createSymbolicLink(dir.resolve("link"), real)
        engine.becomeReady()
        engine.answer = { _, _, _ -> result("<p>x</p>", included = setOf(real.resolve("missing/part.adoc"))) }
        attach()

        preview.build("Text", link.resolve("doc.adoc"), true, link, null)
        runPending()

        assertEquals(listOf(real), watched)
    }

    @Test
    fun `a root not on disk has nothing watched above it`() {
        val gone = dir.resolve("gone")
        engine.becomeReady()
        engine.answer = { _, _, _ -> result("<p>x</p>", included = setOf(gone.resolve("missing/part.adoc"))) }
        attach()

        preview.build("Text", gone.resolve("doc.adoc"), true, gone, null)
        runPending()

        assertEquals(emptyList(), watched)
    }

    @Test
    fun `an included file of a folder not on disk is waited for in the folder above it`() {
        // The engine lists a missing file below the root's real path.
        val real = dir.toRealPath()
        engine.becomeReady()
        engine.answer = { _, _, _ -> result("<p>x</p>", included = setOf(real.resolve("missing/part.adoc"))) }
        attach()

        build()
        runPending()

        assertEquals(listOf(real), watched)
    }

    @Test
    fun `detaching releases the watches and closes the fence sessions`() {
        engine.becomeReady()
        engine.answer = { _, _, _ -> result("<p>x</p>", included = setOf(dir.resolve("part.adoc"))) }
        attach()
        build()
        runPending()

        preview.detach()

        assertEquals(listOf(dir), closed)
        assertTrue(fences.sessions.single().closed)
    }

    @Test
    fun `wiping releases the watches`() {
        engine.becomeReady()
        engine.answer = { _, _, _ -> result("<p>x</p>", included = setOf(dir.resolve("part.adoc"))) }
        attach()
        build()
        runPending()

        preview.wipe()

        assertEquals(listOf(dir), closed)
    }

    @Test
    fun `included files of a build that ends after a wipe are not watched, of one that begins after it are`() {
        engine.becomeReady()
        engine.answer = { _, _, _ -> result("<p>x</p>", included = setOf(dir.resolve("part.adoc"))) }
        attach()
        build()
        preview.wipe()
        runPending()
        assertEquals(emptyList(), watched)

        build()
        runPending()

        assertEquals(listOf(dir), watched)
    }

    @Test
    fun `included files of a build that ends after the detach are not watched`() {
        engine.becomeReady()
        engine.answer = { _, _, _ -> result("<p>x</p>", included = setOf(dir.resolve("part.adoc"))) }
        attach()
        build()
        preview.detach()

        runPending()

        assertEquals(emptyList(), watched)
    }

    @Test
    fun `a saved change of an included file renders again through the real file watcher`() {
        val part = dir.resolve("part.adoc").apply { writeText("Part\n") }.toRealPath()
        FileWatcher(Runnable::run, 20.milliseconds).use { watcher ->
            val changed = CountDownLatch(1)
            val real = AsciidocPreview(engine, fences.registry(), { null }, watcher::watch, Runnable::run)
            engine.becomeReady()
            engine.answer = { _, _, _ -> result("<p>x</p>", included = setOf(part)) }
            real.attach({ changed.countDown() }) { null }
            real.build("include::part.adoc[]", dir.resolve("doc.adoc"), false, dir, null)

            part.writeText("Changed\n")

            assertTrue(changed.await(10, TimeUnit.SECONDS), "no rerender after the include changed")
            real.detach()
        }
    }
}
