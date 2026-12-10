package dev.sluide.editors.asciidoc.editing.links

import dev.sluide.editors.asciidoc.engine.AsciidocConversions
import dev.sluide.editors.asciidoc.engine.EngineNotReady
import dev.sluide.editors.asciidoc.engine.FakeAsciidocConversions
import dev.sluide.editors.asciidoc.engine.startedEngine
import dev.sluide.editors.intelligence.SourceCompletions
import dev.sluide.editors.markupediting.RecordingEditor
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [AsciidocLinkCompletionSource]: what is offered after each link macro and `<<`, with the real engine for anchors. */
class AsciidocLinkCompletionSourceTest {
    @TempDir
    lateinit var root: Path

    private val engine by lazy { startedEngine() }

    private fun file(
        relative: String,
        content: String = "x",
    ): Path {
        val path = root.resolve(relative)
        Files.createDirectories(path.parent)
        return Files.writeString(path, content)
    }

    /** The answer at the `|` of [marked], asked in `doc.adoc` of the root; null when the source has none. */
    private fun answer(
        marked: String,
        conversions: AsciidocConversions = engine,
        project: Path? = root,
        document: Path = root.resolve("doc.adoc"),
    ): SourceCompletions? {
        val editor = RecordingEditor(document)
        val caret = marked.indexOf('|')
        editor.text = marked.removeRange(caret, caret + 1)
        val future = AsciidocLinkCompletionSource(conversions, { project }, Runnable::run).complete(editor, caret)
        return future?.get(10, TimeUnit.SECONDS)
    }

    private fun labels(marked: String) = answer(marked)?.items?.map { it.label }

    @Test
    fun `it is asked at a colon, a slash, a hash and an angle bracket`() {
        assertEquals(
            listOf(":", "/", "#", "<"),
            AsciidocLinkCompletionSource(FakeAsciidocConversions(), { null }).triggerCharacters,
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["xref:|", "include::|", "image::|", "image:|[a]", "link:|", "text xref:|[x]"])
    fun `a macro's target part is completed with the entries of the document's folder, folders first`(marked: String) {
        file("b.adoc")
        file("sub/x.adoc")
        file("a.png")

        assertEquals(listOf("sub/", "a.png", "b.adoc"), labels(marked))
    }

    @Test
    fun `the entries come with a slash and the Folder detail for a folder, the replaced part starts after the macro`() {
        file("sub/x.adoc")
        file("z.adoc")
        val answer = assertNotNull(answer("see xref:|"))

        assertEquals("see xref:".length, answer.anchor)
        assertEquals(listOf("sub/", "z.adoc"), answer.items.map { it.insertText })
        assertEquals(listOf("Folder", null), answer.items.map { it.detail })
    }

    @Test
    fun `a typed folder is listed, relative to the document, and the replaced part starts behind its last slash`() {
        file("sub/deep/x.adoc")
        file("sub/y.adoc")
        file("top.adoc")

        val answer = assertNotNull(answer("xref:sub/|"))
        assertEquals(listOf("deep/", "y.adoc"), answer.items.map { it.label })
        assertEquals("xref:sub/".length, answer.anchor)
        assertEquals(listOf("x.adoc"), labels("xref:sub/deep/x|"))
    }

    @Test
    fun `items start with the fixed part of the typed name, the part before its last word`() {
        file("my-notes.adoc")
        file("my-other.adoc")
        file("zzz.adoc")

        assertEquals(listOf("my-notes.adoc", "my-other.adoc"), labels("xref:my-|"))
        assertEquals(listOf("my-notes.adoc", "my-other.adoc"), labels("xref:my-no|"))
    }

    @Test
    fun `hidden entries are left out and the list is capped at 500`() {
        file(".hidden.adoc")
        repeat(520) { file("many/f%03d.adoc".format(it)) }

        assertEquals(listOf("many/"), labels("xref:|")?.filter { it.startsWith("many") })
        assertEquals(false, labels("xref:|")?.any { it.startsWith(".") })
        assertEquals(500, answer("xref:many/|")?.items?.size)
    }

    @Test
    fun `an image target is relative to the document's imagesdir, other targets are not`() {
        file("img/pic.png")
        file("top.adoc")
        val text = ":imagesdir: img\n\n"

        assertEquals(listOf("pic.png"), labels("${text}image::|"))
        assertEquals(listOf("pic.png"), labels("${text}image:|[]"))
        assertEquals(listOf("img/", "top.adoc"), labels("${text}xref:|"))
        assertEquals(listOf("img/", "top.adoc"), labels("${text}link:|"))
    }

    @Test
    fun `an image target of a document whose imagesdir is a URL has no items`() {
        file("pic.png")

        assertEquals(emptyList(), labels(":imagesdir: https://example.org/img\n\nimage::|"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["//evil/share", "/net/evil/share", "../../outside", "%2E%2E/x", "a\u0000b"])
    fun `an image target of a document whose imagesdir leaves the root has no items and opens no folder`(
        imagesdir: String,
    ) {
        val fake = FakeAsciidocConversions()
        fake.becomeReady()
        fake.answer = { _, _, _ -> FakeAsciidocConversions.result("", imagesdir = imagesdir) }
        val opened = mutableListOf<Path>()
        val editor = RecordingEditor(root.resolve("doc.adoc"))
        editor.text = ":imagesdir: $imagesdir\n\nimage::"
        val source =
            AsciidocLinkCompletionSource(fake, { root }, Runnable::run, list = { folder, _ ->
                opened.add(folder)
                emptyList()
            })

        val items = source.complete(editor, editor.text.length)?.get(10, TimeUnit.SECONDS)?.items

        assertEquals(emptyList(), items)
        assertEquals(emptyList(), opened)
    }

    @Test
    fun `a typed path is listed as typed, outside the root too`() {
        file("outer.txt")
        file("sub/doc.adoc")
        val sub = root.resolve("sub")
        val document = sub.resolve("doc.adoc")

        assertEquals(
            listOf("sub/", "outer.txt"),
            answer("xref:../|", project = sub, document = document)?.items?.map {
                it.label
            },
        )
        assertEquals(
            listOf("sub/", "outer.txt"),
            answer("image::../|", project = sub, document = document)?.items?.map {
                it.label
            },
        )
    }

    @Test
    fun `an image target of a document whose imagesdir is a folder inside the root lists it`() {
        file("img/pic.png")
        file("a/doc.adoc")

        assertEquals(
            listOf(
                "pic.png",
            ),
            answer(":imagesdir: ../img\n\nimage::|", document = root.resolve("a/doc.adoc"))?.items?.map {
                it.label
            },
        )
    }

    @Test
    fun `an image target waits for the engine, others do not`() {
        file("pic.png")
        val starting = FakeAsciidocConversions()
        starting.failStart(IllegalStateException("no engine"))

        assertEquals(emptyList(), answer("image::|", starting)?.items)
        assertEquals(listOf("pic.png"), answer("xref:|", starting)?.items?.map { it.label })
    }

    @Test
    fun `an include lists only what the root allows`() {
        file("outside/x.adoc")
        file("project/in.adoc")
        val project = root.resolve("project")
        val document = project.resolve("doc.adoc")

        assertEquals(emptyList(), answer("include::../|", project = project, document = document)?.items)
        assertEquals(
            listOf("in.adoc"),
            answer("include::|", project = project, document = document)?.items?.map { it.label },
        )
        assertEquals(
            listOf("outside/", "project/"),
            answer("xref:../|", project = project, document = document)?.items?.map { it.label },
            "a link target may leave the project",
        )
    }

    @Test
    fun `an include through a link out of the root lists nothing`() {
        file("outside/x.adoc")
        file("project/in.adoc")
        val project = root.resolve("project")
        val link = project.resolve("away")
        assumeTrue(runCatching { Files.createSymbolicLink(link, root.resolve("outside")) }.isSuccess, "no symlinks")

        assertEquals(
            emptyList(),
            answer("include::away/|", project = project, document = project.resolve("d.adoc"))?.items,
        )
    }

    @Test
    fun `without a project folder the root is the document's folder`() {
        file("project/in.adoc")
        file("outside.adoc")

        assertEquals(
            emptyList(),
            answer("include::../|", project = null, document = root.resolve("project/d.adoc"))?.items,
        )
    }

    @Test
    fun `a name with whitespace or an opening bracket is inserted percent-encoded, its label as is`() {
        file("my notes.adoc")
        file("a[1].adoc")
        val items = assertNotNull(answer("xref:|")).items

        assertEquals(listOf("a[1].adoc", "my notes.adoc"), items.map { it.label })
        assertEquals(listOf("a%5B1%5D.adoc", "my%20notes.adoc"), items.map { it.insertText })
    }

    @Test
    fun `a folder with whitespace keeps completing after its encoded slash, a typed escape names the folder`() {
        file("my dir/x.adoc")

        assertEquals("my%20dir/", assertNotNull(answer("xref:|")).items.single { it.label.startsWith("my") }.insertText)
        assertEquals(listOf("x.adoc"), labels("xref:my%20dir/|"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "----\nxref:|\n----",
            "....\nimage::|\n....",
            "++++\nxref:|\n++++",
            "////\nxref:|\n////",
            "```yaml\nxref:|\n```",
            "```\nxref:|\n```",
            "// xref:|",
            "-----\n----\nxref:|\n----\n-----",
        ],
    )
    fun `nothing is completed inside verbatim blocks and comments`(marked: String) {
        file("a.adoc")

        assertNull(answer(marked))
    }

    @Test
    fun `completion works again after a verbatim block closed`() {
        file("a.adoc")

        assertEquals(listOf("a.adoc"), labels("----\ncode\n----\nxref:a|"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["plain text|", "xref:a b|", "xref:a[|", "see include::|", " image::|", "link|"],
    )
    fun `no macro target at the caret gives no answer`(marked: String) {
        assertNull(answer(marked))
    }

    @Test
    fun `anchors of this text are offered after a double angle bracket and after xref hash, as the engine sees them`() {
        val text = "[[intro]]\n== First\n\nPara [[inline]]x\n\n"

        val angle = assertNotNull(answer("${text}see <<|"))
        assertEquals(setOf("intro", "inline"), angle.items.map { it.label }.toSet())
        assertEquals("${text}see <<".length, angle.anchor)
        assertEquals(angle.items.map { it.label }, answer("${text}see xref:#|[]")?.items?.map { it.label })
    }

    @Test
    fun `typed anchors are filtered by the fixed part of the fragment`() {
        val text = "[[sec-one]]\n== One\n\n[[sec-two]]\n== Two\n\n[[other]]\n== Other\n\n"

        assertEquals(listOf("sec-one", "sec-two"), labels("$text<<sec-|"))
        assertEquals(listOf("sec-one", "sec-two"), labels("$text<<sec-t|"), "filtered by the popup beyond the word")
    }

    @Test
    fun `the anchors of another file come after its name and a hash`() {
        file("other.adoc", "[[remote]]\n== Remote\n")

        val answer = assertNotNull(answer("xref:other.adoc#|"))
        assertEquals(setOf("remote"), answer.items.map { it.label }.toSet())
        assertEquals("xref:other.adoc#".length, answer.anchor)
    }

    @Test
    fun `the anchors of a file in a folder are found, an escaped name is decoded`() {
        file("my dir/o t.adoc", "[[deep]]\n== D\n")

        assertEquals(setOf("deep"), labels("xref:my%20dir/o%20t.adoc#|")?.toSet())
    }

    @Test
    fun `the anchors of a file over one mebibyte, outside the root or no AsciiDoc are not offered`() {
        file("project/big.adoc", "[[x]]\n== X\n" + "a".repeat((1 shl 20) + 1))
        file("outside.adoc", "[[y]]\n== Y\n")
        file("project/data.txt", "[[z]]\n== Z\n")
        val project = root.resolve("project")
        val document = project.resolve("d.adoc")

        assertEquals(emptyList(), answer("xref:big.adoc#|", project = project, document = document)?.items)
        assertEquals(emptyList(), answer("xref:../outside.adoc#|", project = project, document = document)?.items)
        assertEquals(emptyList(), answer("xref:data.txt#|", project = project, document = document)?.items)
        assertEquals(emptyList(), answer("xref:gone.adoc#|", project = project, document = document)?.items)
    }

    @Test
    fun `the anchors of a file behind a link out of the root are not offered`() {
        file("outside.adoc", "[[y]]\n== Y\n")
        file("project/x.txt")
        val project = root.resolve("project")
        assumeTrue(
            runCatching { Files.createSymbolicLink(project.resolve("l.adoc"), root.resolve("outside.adoc")) }.isSuccess,
            "no symlinks",
        )

        assertEquals(
            emptyList(),
            answer("xref:l.adoc#|", project = project, document = project.resolve("d.adoc"))?.items,
        )
    }

    @Test
    fun `a hash after another macro than xref has no completion`() {
        file("a.adoc", "[[x]]\n")

        assertNull(answer("link:a.adoc#|"))
        assertNull(answer("image::a.png#|"))
    }

    @Test
    fun `the answer is none while the engine is not ready for the anchors`() {
        val failed = FakeAsciidocConversions()
        failed.failStart(IllegalStateException("no engine"))

        assertEquals(emptyList(), answer("<<|", failed)?.items)
    }

    @Test
    fun `an engine that is not ready when the conversion starts gives no items`() {
        val engine = FakeAsciidocConversions()
        engine.ready = true
        engine.answer = { _, _, _ -> throw EngineNotReady() }

        assertEquals(emptyList(), answer("<<|", engine)?.items)
    }

    @Test
    fun `the conversion is of the editor's text and file under the preview's root`() {
        val fake = FakeAsciidocConversions()
        fake.becomeReady()
        fake.answer = { _, _, _ -> FakeAsciidocConversions.result("", anchors = mapOf("a" to 0)) }

        val items = answer("[[a]]\n<<|", fake)?.items

        assertEquals(listOf("a"), items?.map { it.label })
        val call = fake.calls.single()
        assertEquals("[[a]]\n<<", call.text)
        assertEquals(root.resolve("doc.adoc"), call.file)
        assertEquals(root, call.root)
    }

    @Test
    fun `the wait for a cold engine ends after the given time, and nothing converts when it is ready later`() {
        val fake = FakeAsciidocConversions()
        val editor = RecordingEditor(root.resolve("doc.adoc"))
        editor.text = "<<"
        val source = AsciidocLinkCompletionSource(fake, { root }, Runnable::run, Duration.ofMillis(100))

        val answer = assertNotNull(source.complete(editor, 2)).get(10, TimeUnit.SECONDS)
        fake.becomeReady()

        assertEquals(emptyList(), answer.items)
        assertEquals(emptyList(), fake.calls)
    }

    @Test
    fun `a request cancelled before it runs converts nothing, though the engine is ready`() {
        val fake = FakeAsciidocConversions()
        fake.becomeReady()
        val editor = RecordingEditor(root.resolve("doc.adoc"))
        editor.text = "<<"
        var queued = Runnable {}
        val source = AsciidocLinkCompletionSource(fake, { root }, { queued = it })

        assertNotNull(source.complete(editor, 2)).cancel(false)
        queued.run()

        assertEquals(emptyList(), fake.calls)
    }

    @Test
    fun `the production executor runs its task on a virtual thread named for the link completion`() {
        val thread = CompletableFuture<Thread>()

        linkCompletionThreads.execute { thread.complete(Thread.currentThread()) }

        val ran = thread.get(10, TimeUnit.SECONDS)
        assertTrue(ran.isVirtual)
        assertEquals("asciidoc-link-completion", ran.name)
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "don't|don%27t", "a--b|a%2D%2Db", "__init__|./%5F%5Finit%5F%5F", "C#x|C%23x", "-x.adoc|./%2Dx.adoc",
            "[d] n.adoc|./%5Bd%5D%20n.adoc", "a?b+c{d}.adoc|a%3Fb%2Bc%7Bd%7D.adoc", "a..b.adoc|a%2E.b.adoc",
            "notes (1).adoc|notes%20%281%29.adoc", "a[1].adoc|a%5B1%5D.adoc",
            "notes-draft_1.v2.adoc|notes-draft_1.v2.adoc", "grüße.adoc|grüße.adoc", "a%b.adoc|a%25b.adoc",
            "a\"b.adoc|a%22b.adoc",
            "a-b.adoc|a-b.adoc", "a-b|a-b", "a_b|a_b", "a.b|a.b",
            "a-|a%2D", "a.|a%2E", "x_y.adoc|x_y.adoc", "a-.adoc|a%2D.adoc",
        ],
    )
    fun `a name is inserted so that Asciidoctor reads it back as written`(
        name: String,
        inserted: String,
    ) {
        val made = runCatching { file(name) }.isSuccess
        assumeTrue(made, "the file system refuses the name")

        assertEquals(listOf(inserted), assertNotNull(answer("xref:|")).items.map { it.insertText })
    }

    @Test
    fun `the dot-slash that guards a leading percent is written only at the start of the target`() {
        file("sub/-x.adoc")
        file("-y.adoc")

        assertEquals(listOf("sub/", "./%2Dy.adoc"), answer("xref:|")?.items?.map { it.insertText })
        assertEquals(listOf("%2Dx.adoc"), answer("xref:sub/|")?.items?.map { it.insertText })
    }

    @Test
    fun `a typed escape in the name gives the labels in their written form, so that the popup filters by them`() {
        file("my notes.adoc")

        val items = assertNotNull(answer("xref:my%20no|")).items

        assertEquals(listOf("my%20notes.adoc"), items.map { it.label })
        assertEquals(listOf("my%20notes.adoc"), items.map { it.insertText })
    }

    @Test
    fun `an encoded dot-dot leaves the folder only for a link, never for an include or another file's ids`() {
        file("outside/x.adoc", "[[a]]\n== A\n")
        file("project/in.adoc")
        val project = root.resolve("project")
        val document = project.resolve("d.adoc")

        assertEquals(emptyList(), answer("include::%2E%2E/|", project = project, document = document)?.items)
        assertEquals(emptyList(), answer("xref:%2E%2E/outside/x.adoc#|", project = project, document = document)?.items)
        assertEquals(
            listOf("outside/", "project/"),
            answer("xref:%2E%2E/|", project = project, document = document)?.items?.map { it.label },
        )
    }

    @Test
    fun `the line of the caret is the one it is on, with text behind it and lines before`() {
        file("a.adoc")

        assertEquals(listOf("a.adoc"), labels("first\nsee xref:|\nnext line\n"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["//\nxref:|", "///x xref:|", "xlink:|", "ximage:|[]", "text\n  xref:|", "a+b xref:|", "+a+ xref:|"],
    )
    fun `a macro after a triple slash, a word character or a lone plus still completes`(marked: String) {
        file("a.adoc")

        assertEquals(listOf("a.adoc"), labels(marked))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "text\n\n  xref:|", "\n  xref:|", "text\n\n\txref:|", "text\n\n  one\n  two xref:|", "+xref:|",
            "pass:[xref:|", "pass:q[xref:|", "text +xref:|",
        ],
    )
    fun `nothing is completed in an indented literal paragraph or a passthrough`(marked: String) {
        file("a.adoc")

        assertNull(answer(marked))
    }

    @Test
    fun `the replaced part of a target on a later line starts at its offset in the text`() {
        file("a.adoc")

        assertEquals("first\nsee xref:".length, answer("first\nsee xref:|")?.anchor)
        assertEquals("first\nxref:sub/".length, answer("first\nxref:sub/|")?.anchor)
    }

    @Test
    fun `an empty hash after a double angle bracket completes the anchors of this text`() {
        val answer = assertNotNull(answer("[[a]]\n== A\n\n<<#|"))

        assertEquals(listOf("a"), answer.items.map { it.label })
        assertEquals("[[a]]\n== A\n\n<<#".length, answer.anchor)
    }

    @Test
    fun `a double angle bracket with a file name and a hash completes the anchors of that file`() {
        file("other.adoc", "[[remote]]\n== Remote\n")

        assertEquals(listOf("remote"), labels("see <<other.adoc#|"))
    }

    @Test
    fun `the anchors of this very file by its name come from the text, not the disk`() {
        file("doc.adoc", "[[old]]\n== Old\n")

        assertEquals(listOf("new"), labels("[[new]]\n== New\n\nxref:doc.adoc#|"))
    }

    @Test
    fun `anchors come in document order with their line as the detail`() {
        val fake = FakeAsciidocConversions()
        fake.becomeReady()
        fake.answer = { _, _, _ -> FakeAsciidocConversions.result("", anchors = mapOf("b" to 5, "a" to 1, "c" to 9)) }

        val items = assertNotNull(answer("<<|", fake)).items

        assertEquals(listOf("a", "b", "c"), items.map { it.label })
        assertEquals(listOf("Line 2", "Line 6", "Line 10"), items.map { it.detail })
    }

    @Test
    fun `the typed fragment keeps no fixed part when it is only word characters, digits and underscores included`() {
        val fake = FakeAsciidocConversions()
        fake.becomeReady()
        val anchors = mapOf("sec_a" to 0, "sec1" to 1, "other" to 2)
        fake.answer = { _, _, _ -> FakeAsciidocConversions.result("", anchors = anchors) }

        assertEquals(listOf("sec_a", "sec1", "other"), answer("<<sec_|", fake)?.items?.map { it.label })
        assertEquals(listOf("sec_a", "sec1", "other"), answer("<<sec1|", fake)?.items?.map { it.label })
        assertEquals(listOf("sec_a", "sec1", "other"), answer("xref:#sec_a|[]", fake)?.items?.map { it.label })
    }

    @Test
    fun `a typed name of word characters and underscores keeps no fixed part`() {
        file("foo_bar.adoc")
        file("foo_baz.adoc")
        file("other.adoc")

        assertEquals(listOf("foo_bar.adoc", "foo_baz.adoc", "other.adoc"), labels("xref:foo_ba|"))
        assertEquals(listOf("foo_bar.adoc", "foo_baz.adoc", "other.adoc"), labels("xref:foo1|"))
    }

    @Test
    fun `a line of one repeated character that is no verbatim delimiter does not hide the macro`() {
        file("a.adoc")

        assertEquals(listOf("a.adoc"), labels("aaaa\nxref:|"))
        assertEquals(listOf("a.adoc"), labels("====\nxref:|"))
        assertEquals(listOf("a.adoc"), labels("---\nxref:|"))
    }

    @Test
    fun `a target the file system refuses has no items`() {
        file("a.adoc")

        assertEquals(emptyList(), answer("xref:a\u0000b/|")?.items)
        assertEquals(emptyList(), answer("xref:a\u0000b.adoc#|")?.items)
    }

    @Test
    fun `a document without a folder has no answer`() {
        val editor = RecordingEditor(Path.of("/"))
        editor.text = "xref:"

        assertNull(AsciidocLinkCompletionSource(FakeAsciidocConversions(), { root }, Runnable::run).complete(editor, 5))
    }

    @Test
    fun `the root is the project folder for a document in a subfolder, written relative or with dots too`() {
        file("sub/in.adoc")
        file("top.adoc")
        val document = root.resolve("sub/doc.adoc")
        val relative = Path.of("").toAbsolutePath().relativize(root)
        assumeTrue(relative.toString().isNotEmpty() && !relative.isAbsolute)

        fun includable(project: Path) =
            answer("include::../|", project = project, document = document)?.items?.map { it.label }

        assertEquals(listOf("sub/", "top.adoc"), includable(root))
        assertEquals(emptyList(), answer("include::../../|", project = root, document = document)?.items)
        assertEquals(listOf("sub/", "top.adoc"), includable(relative))
        assertEquals(listOf("sub/", "top.adoc"), includable(root.resolve("sub/..")))
    }

    @Test
    fun `a document outside the project folder has its own folder as the root`() {
        file("elsewhere/in.adoc")
        file("project/p.adoc")

        val items = answer("include::|", project = root.resolve("project"), document = root.resolve("elsewhere/d.adoc"))

        assertEquals(listOf("in.adoc"), items?.items?.map { it.label })
    }

    @Test
    fun `a failing conversion fails the future instead of hanging`() {
        val fake = FakeAsciidocConversions()
        fake.becomeReady()
        fake.answer = { _, _, _ -> throw UnsupportedOperationException("boom") }

        val failure = assertFailsWith<ExecutionException> { answer("<<|", fake) }

        assertIs<UnsupportedOperationException>(failure.cause)
    }

    @Test
    fun `it waits for an engine that is still starting`() {
        val fake = FakeAsciidocConversions()
        fake.answer = { _, _, _ -> FakeAsciidocConversions.result("", anchors = mapOf("late" to 0)) }
        // The engine is asked to start once the completion waits for it; it is ready a moment later.
        val starting =
            Thread {
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
                while (fake.starts == 0 && System.nanoTime() < deadline) Thread.sleep(5)
                fake.becomeReady()
            }
        starting.start()

        assertEquals(listOf("late"), answer("<<|", fake)?.items?.map { it.label })
    }

    @Test
    fun `the imagesdir of a URL is not resolved as a folder named like it`() {
        val made =
            runCatching { Files.createDirectories(root.resolve("https:/example.org/img")) }
                .onSuccess { Files.writeString(root.resolve("https:/example.org/img/pic.png"), "x") }
                .isSuccess
        assumeTrue(made, "no folder named with a colon")

        assertEquals(emptyList(), labels(":imagesdir: https://example.org/img\n\nimage::|")?.filter { it == "pic.png" })
    }

    @Test
    fun `a target that is the file system root has no anchors to read`() {
        assertEquals(emptyList(), answer("xref:/#|")?.items)
    }

    @Test
    fun `another file that the engine cannot convert has no anchors to offer`() {
        file("other.adoc", "[[a]]\n== A\n")
        val fake = FakeAsciidocConversions()
        fake.becomeReady()
        fake.answer = { _, _, _ -> throw EngineNotReady() }

        assertEquals(emptyList(), answer("xref:other.adoc#|", fake)?.items)
    }
}
