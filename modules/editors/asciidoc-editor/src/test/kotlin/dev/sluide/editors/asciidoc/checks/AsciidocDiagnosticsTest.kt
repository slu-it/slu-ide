package dev.sluide.editors.asciidoc.checks

import dev.sluide.editors.asciidoc.engine.AsciidocConversions
import dev.sluide.editors.asciidoc.engine.AsciidocProblem
import dev.sluide.editors.asciidoc.engine.AsciidocResult
import dev.sluide.editors.asciidoc.engine.EngineNotReady
import dev.sluide.editors.asciidoc.engine.FakeAsciidocConversions
import dev.sluide.editors.asciidoc.engine.startedEngine
import dev.sluide.editors.asciidoc.engine.within
import dev.sluide.editors.intelligence.SourceDiagnostic
import dev.sluide.editors.intelligence.SourceSeverity
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** [AsciidocDiagnostics]: Asciidoctor's problems on their lines, and the link checks Asciidoctor does not do. */
class AsciidocDiagnosticsTest {
    @TempDir
    lateinit var root: Path

    private val engine by lazy { startedEngine() }

    private val document get() = root.resolve("doc.adoc")

    private fun file(
        relative: String,
        content: String = "x",
    ): Path {
        val path = root.resolve(relative)
        Files.createDirectories(path.parent)
        return Files.writeString(path, content)
    }

    private fun analyze(
        text: String,
        conversions: AsciidocConversions = engine,
        project: Path? = root,
        file: Path = document,
        cancelled: () -> Boolean = { false },
        exists: ((Path) -> Boolean)? = null,
    ) = (
        if (exists ==
            null
        ) {
            AsciidocDiagnostics(conversions, { project })
        } else {
            AsciidocDiagnostics(conversions, { project }, exists)
        }
    ).analyze(file, text, cancelled)

    /** What a diagnostic covers in [text], with its code, as `code: covered text`. */
    private fun shown(
        text: String,
        found: List<SourceDiagnostic>,
    ) = found.map { "${it.code}: ${text.substring(it.start, it.end)}" }

    private fun ready(vararg problems: AsciidocProblem): FakeAsciidocConversions {
        val fake = FakeAsciidocConversions()
        fake.becomeReady()
        fake.answer = { _, _, _ -> FakeAsciidocConversions.result("", problems = problems.toList()) }
        return fake
    }

    /**
     * A ready engine that converts `doc.adoc` for real, so that its references are the ones Asciidoctor renders, and
     * answers every other file as [others] does.
     */
    private fun hybrid(
        others: (String) -> AsciidocResult = { FakeAsciidocConversions.result("") },
    ): FakeAsciidocConversions {
        val fake = FakeAsciidocConversions()
        fake.becomeReady()
        fake.answer = { text, file, root ->
            if (file.fileName.toString() == "doc.adoc") engine.convert(text, file, root) else others(text)
        }
        return fake
    }

    @Test
    fun `a problem covers its whole line without the line break, with its severity, message and the code`() {
        val text = "a\nbb b\r\nccc"
        val fake =
            ready(
                AsciidocProblem(1, SourceSeverity.WARNING, "w"),
                AsciidocProblem(2, SourceSeverity.ERROR, "e"),
                AsciidocProblem(0, SourceSeverity.INFORMATION, "i"),
            )

        val found = analyze(text, fake)

        assertEquals(
            listOf(
                SourceDiagnostic(2, 6, SourceSeverity.WARNING, "w", "asciidoctor"),
                SourceDiagnostic(8, 11, SourceSeverity.ERROR, "e", "asciidoctor"),
                SourceDiagnostic(0, 1, SourceSeverity.INFORMATION, "i", "asciidoctor"),
            ),
            found,
        )
    }

    @Test
    fun `a problem without a line is on the first line, one past the last line on the last`() {
        val fake =
            ready(AsciidocProblem(null, SourceSeverity.ERROR, "n"), AsciidocProblem(9, SourceSeverity.ERROR, "x"))

        assertEquals(
            listOf(
                SourceDiagnostic(0, 2, SourceSeverity.ERROR, "n", "asciidoctor"),
                SourceDiagnostic(3, 5, SourceSeverity.ERROR, "x", "asciidoctor"),
            ),
            analyze("ab\ncd", fake),
        )
        assertEquals(
            listOf(
                SourceDiagnostic(0, 0, SourceSeverity.ERROR, "n", "asciidoctor"),
                SourceDiagnostic(0, 0, SourceSeverity.ERROR, "x", "asciidoctor"),
            ),
            analyze("", fake),
        )
    }

    @Test
    fun `the conversion is of the file's text under the preview's root`() {
        val fake = ready()

        analyze("text", fake)

        val call = fake.calls.single()
        assertEquals("text", call.text)
        assertEquals(document, call.file)
        assertEquals(root, call.root)
    }

    @Test
    fun `without a project folder, or outside it, the root is the file's folder`() {
        val fake = ready()

        analyze("t", fake, project = null)
        analyze("t", fake, project = root.resolve("elsewhere"))

        assertEquals(listOf(root, root), fake.calls.map { it.root })
    }

    @Test
    fun `an engine that fails to start gives no diagnostics`() {
        val fake = FakeAsciidocConversions()
        fake.failStart(IllegalStateException("no engine"))

        assertEquals(emptyList(), analyze("link:gone.html[x]", fake))
    }

    @Test
    fun `an engine that is not ready when it converts gives no diagnostics`() {
        val fake = ready()
        fake.answer = { _, _, _ ->
            throw dev.sluide.editors.asciidoc.engine
                .EngineNotReady()
        }

        assertEquals(emptyList(), analyze("link:gone.html[x]", fake))
    }

    @Test
    fun `a run cancelled while the engine converts gives nothing`() {
        var cancelled = false
        val fake = ready(AsciidocProblem(0, SourceSeverity.ERROR, "late"))
        fake.answer = { _, _, _ ->
            cancelled = true
            FakeAsciidocConversions.result("", problems = listOf(AsciidocProblem(0, SourceSeverity.ERROR, "late")))
        }

        assertEquals(emptyList(), analyze("link:gone.html[x]", fake, cancelled = { cancelled }))
    }

    @Test
    fun `a run cancelled before the engine is ready gives nothing and converts nothing`() {
        val fake = FakeAsciidocConversions()

        assertEquals(emptyList(), analyze("a", fake, cancelled = { true }))
        assertEquals(emptyList(), fake.calls)
    }

    @Test
    fun `a missing include is Asciidoctor's error on its line and no second finding of ours`() {
        val text = "text\n\ninclude::gone.adoc[]\n"

        val found = analyze(text)

        assertEquals(listOf("asciidoctor: include::gone.adoc[]"), shown(text, found))
        assertEquals(SourceSeverity.ERROR, found.single().severity)
    }

    @Test
    fun `a missing target of link, image and xref is a warning over the target`() {
        val text =
            "see link:gone.html[a] and image:gone.png[b] and xref:gone.adoc[c]\n\nimage::pic.png[]\n\nlink:ok.html[]\n"
        file("ok.html")

        val found = analyze(text)

        assertEquals(
            listOf(
                "broken-link: gone.html",
                "broken-link: gone.png",
                "broken-link: gone.adoc",
                "broken-link: pic.png",
            ),
            shown(text, found),
        )
        assertEquals(
            listOf(
                "Link target not found: gone.html",
                "Image not found: gone.png",
                "Link target not found: gone.adoc",
                "Image not found: pic.png",
            ),
            found.map { it.message },
        )
        assertTrue(found.all { it.severity == SourceSeverity.WARNING })
    }

    @Test
    fun `existing targets, also with escapes and in folders, are not reported`() {
        file("my notes.html")
        file("sub/a.png")
        file("sub/other.adoc")
        val text =
            "link:my%20notes.html[a] image::sub/a.png[] xref:sub/other.adoc[b] link:sub[f] link:./sub/../sub/a.png[]\n"

        assertEquals(emptyList(), analyze(text))
    }

    @Test
    fun `an image is relative to the imagesdir of the document`() {
        file("img/pic.png")
        val text = ":imagesdir: img\n\nimage::pic.png[]\n\nimage::gone.png[]\n\nlink:pic.png[]\n"

        assertEquals(listOf("broken-link: gone.png", "broken-link: pic.png"), shown(text, analyze(text)))
    }

    @Test
    fun `an image of a document whose imagesdir is a URL is not checked`() {
        val text = ":imagesdir: https://example.org/img\n\nimage::pic.png[]\n"

        assertEquals(emptyList(), analyze(text))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "link:https://example.org/x[a]", "link:mailto:a@b.org[a]", "image::https://example.org/x.png[]",
            "image::data:image/png;base64,AAAA[]", "link:#id[a]", "image::{imagesbase}/x.png[]",
            "link:{url}/page.html[a]", "xref:{target}[a]", "link:file:///etc/hostname[a]",
        ],
    )
    fun `URLs, attribute references and fragments alone are not checked`(text: String) {
        assertEquals(emptyList(), analyze(text + "\n").filter { it.code != "asciidoctor" })
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "----\nlink:gone.html[a]\n----", "....\nimage::gone.png[]\n....", "++++\nxref:gone.adoc[]\n++++",
            "////\nlink:gone.html[a]\n////", "// link:gone.html[a]",
        ],
    )
    fun `verbatim blocks and comments are not checked`(text: String) {
        assertEquals(emptyList(), analyze(text + "\n").filter { it.code != "asciidoctor" })
    }

    @Test
    fun `a macro right behind a word character is one for Asciidoctor, so it is checked`() {
        val text = "xlink:gone.html[a] and (link:gone.html[b]) and a.link:gone.html[c] ximage:gone.png[d]\n"

        assertEquals(
            listOf(
                "broken-link: gone.html",
                "broken-link: gone.html",
                "broken-link: gone.html",
                "broken-link: gone.png",
            ),
            shown(text, analyze(text)),
        )
    }

    @Test
    fun `a block image macro counts only at the line start`() {
        val text = "image::gone.png[]\n x image::gone2.png[]\n"

        assertEquals(listOf("broken-link: gone.png"), shown(text, analyze(text)))
    }

    @Test
    fun `an xref to an id missing in another file is a warning from the hash on, a present one is fine`() {
        file("other.adoc", "[[here]]\n== Here\n")
        val text = "xref:other.adoc#here[a] xref:other.adoc#nope[b]\n"

        val found = analyze(text)

        assertEquals(listOf("broken-anchor: #nope"), shown(text, found))
        assertEquals("No id #nope in other.adoc", found.single().message)
        assertEquals(SourceSeverity.WARNING, found.single().severity)
    }

    @Test
    fun `an xref to this very file by its name is checked against the text, not the disk`() {
        file("doc.adoc", "[[old]]\n")
        val text = "[[new]]\ntext\n\nxref:doc.adoc#new[a] xref:doc.adoc#old[b]\n"

        assertEquals(listOf("broken-anchor: #old"), shown(text, analyze(text)))
    }

    @Test
    fun `an xref to a file that is missing is the file warning only, not an anchor one`() {
        val text = "xref:gone.adoc#x[a]\n"

        assertEquals(listOf("broken-link: gone.adoc#x"), shown(text, analyze(text)))
    }

    @Test
    fun `internal references are left to Asciidoctor, we add nothing for them`() {
        val text = "[[a]]\ntext <<a>> <<b>> xref:#a[x] xref:#b[y] xref:b[z]\n"

        assertEquals(emptyList(), analyze(text).filter { it.code != "asciidoctor" })
    }

    @Test
    fun `the other file is converted once for several xrefs and under the same root`() {
        file("sub/other.adoc", "[[a]]\n[[b]]\n")
        val fake = hybrid { FakeAsciidocConversions.result("", anchors = mapOf("a" to 0)) }
        val text = "xref:sub/other.adoc#a[] xref:sub/other.adoc#b[] xref:sub/other.adoc#c[]\n"

        val found = analyze(text, fake)

        assertEquals(2, fake.calls.size, "the document and the other file")
        assertEquals(root.resolve("sub/other.adoc").toRealPath(), fake.calls.last().file)
        assertEquals(root, fake.calls.last().root)
        assertEquals(
            listOf("broken-anchor: #b", "broken-anchor: #c"),
            shown(
                text,
                found.filter {
                    it.code !=
                        "asciidoctor"
                },
            ),
        )
    }

    @Test
    fun `a target outside the root is never looked up, and its file is never read or converted`() {
        val outside = file("outside/o.adoc", "[[x]]\n")
        file("project/doc.adoc")
        val project = root.resolve("project")
        val looked = mutableListOf<Path>()
        val fake = hybrid()
        val text =
            "xref:../outside/o.adoc#nope[a] link:${outside.toString().replace(" ", "%20")}[b] " +
                "link:../../../../etc/passwd[c] link:%2E%2E/outside/o.adoc[d] image:://host/share/x.png[] " +
                "image::/net/host/x.png[] xref:%2E%2E/outside.adoc#a[e]\n"

        val found =
            analyze(text, fake, project = project, file = project.resolve("doc.adoc"), exists = {
                looked.add(it)
                true
            })

        assertEquals(1, fake.calls.size)
        assertEquals(emptyList(), looked, "no look-up outside the root")
        assertEquals(emptyList(), found.filter { it.code != "asciidoctor" })
    }

    @Test
    fun `a file behind a link out of the root is not read for its ids`() {
        file("outside.adoc", "[[x]]\n")
        file("project/doc.adoc")
        val project = root.resolve("project")
        assumeTrue(
            runCatching { Files.createSymbolicLink(project.resolve("l.adoc"), root.resolve("outside.adoc")) }.isSuccess,
            "no symlinks",
        )
        val fake = hybrid()

        val found = analyze("xref:l.adoc#nope[a]\n", fake, project = project, file = project.resolve("doc.adoc"))

        assertEquals(emptyList(), found.filter { it.code != "asciidoctor" })
        assertEquals(1, fake.calls.size)
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `a named pipe that looks like an AsciiDoc file is never opened, which would block for ever`() {
        val pipe = root.resolve("pipe.adoc")
        // Where mkfifo is missing (Windows) the test cannot run.
        val made = runCatching { ProcessBuilder("mkfifo", pipe.toString()).start().waitFor() == 0 }.getOrDefault(false)
        assumeTrue(made, "mkfifo is not available")
        val fake = hybrid()

        assertEquals(emptyList(), analyze("xref:pipe.adoc#nope[a]\n", fake).filter { it.code != "asciidoctor" })
        assertEquals(1, fake.calls.size)
    }

    @Test
    fun `a file over one mebibyte, no AsciiDoc or no UTF-8 is not checked for ids`() {
        file("big.adoc", "[[x]]\n" + "a".repeat((1 shl 20) + 1))
        file("data.txt", "[[x]]\n")
        Files.write(root.resolve("binary.adoc"), byteArrayOf(0xC3.toByte(), 0x28, 0xFF.toByte()))
        file("dir.adoc/f.txt")
        val fake = hybrid()

        val found = analyze("xref:big.adoc#n[] xref:data.txt#n[] xref:binary.adoc#n[] xref:dir.adoc#n[]\n", fake)

        assertEquals(emptyList(), found.filter { it.code != "asciidoctor" })
        assertEquals(1, fake.calls.size)
    }

    @Test
    fun `a file of exactly one mebibyte is read`() {
        val head = "[[x]]\n"
        Files.write(root.resolve("edge.adoc"), (head + "a".repeat((1 shl 20) - head.length)).toByteArray())
        val fake = hybrid()

        analyze("xref:edge.adoc#n[]\n", fake)

        assertEquals(2, fake.calls.size)
    }

    @Test
    fun `an xref to a bare id has no file and is not checked`() {
        val text = "xref:intro[a] xref:section-two[b]\n"

        assertEquals(emptyList(), analyze(text).filter { it.code != "asciidoctor" })
    }

    @Test
    fun `the root is the project folder for a file in a subfolder, written relative or with dots too`() {
        val fake = ready()
        val file = root.resolve("sub/doc.adoc")
        val relative = Path.of("").toAbsolutePath().relativize(root)
        assumeTrue(relative.toString().isNotEmpty() && !relative.isAbsolute)

        analyze("t", fake, project = root, file = file)
        analyze("t", fake, project = relative, file = file)
        analyze("t", fake, project = root.resolve("sub/.."), file = file)

        assertEquals(listOf(root, root, root), fake.calls.map { it.root })
    }

    @Test
    fun `a file without a folder is checked under itself as the root`() {
        val fake = ready()

        analyze("t", fake, project = null, file = Path.of("/"))

        assertEquals(Path.of("/"), fake.calls.single().root)
    }

    @Test
    fun `it waits for an engine that is still starting`() {
        val fake = FakeAsciidocConversions()
        val late = AsciidocProblem(0, SourceSeverity.ERROR, "late")
        fake.answer = { _, _, _ -> FakeAsciidocConversions.result("", problems = listOf(late)) }
        // The engine is asked to start once the check waits for it; it is ready a moment later.
        val starting =
            Thread {
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
                while (fake.starts == 0 && System.nanoTime() < deadline) Thread.sleep(5)
                fake.becomeReady()
            }
        starting.start()

        val found = analyze("t", fake, cancelled = within(10))

        assertEquals(listOf("late"), found.map { it.message })
    }

    @Test
    fun `a run cancelled before another file is read does not convert it`() {
        file("other.adoc", "[[a]]\n")
        val fake = hybrid()
        var asked = 0
        // The first question is the engine's readiness wait, the second the check after the conversion, the third the
        // one before the other file's.
        val found = analyze("xref:other.adoc#nope[a]\n", fake, cancelled = { asked++ >= 2 })

        assertEquals(emptyList(), found.filter { it.code != "asciidoctor" })
        assertEquals(3, asked)
        assertEquals(1, fake.calls.size)
    }

    @Test
    fun `a fragment and a query of a link target are not part of the file name`() {
        file("ok.html")
        file("sub/page.html")
        val text = "link:ok.html#part[a] link:ok.html?x=1[b] link:sub/page.html#p[c]\n"

        assertEquals(emptyList(), analyze(text))
        val missing = "link:gone.html#part[a]\n"
        assertEquals(listOf("broken-link: gone.html#part"), shown(missing, analyze(missing)))
    }

    @Test
    fun `a question mark in an image target is part of the file name`() {
        val made = runCatching { Files.writeString(root.resolve("a?b.png"), "x") }.isSuccess
        assumeTrue(made, "no file named with a question mark")
        val missing = "image::a?c.png[]\n"

        assertEquals(emptyList(), analyze("image::a?b.png[]\n"))
        assertEquals(listOf("broken-link: a?c.png"), shown(missing, analyze(missing)))
    }

    @Test
    fun `an xref is a file for Asciidoctor when it has an extension or a hash, else an id it reports itself`() {
        file("other.adoc", "[[a]]\n== A\n")
        val text =
            "xref:sub/gone[a] xref:bare[b] xref:other#a[c] xref:other#nope[d] xref:gone#a[e] " +
                "xref:-dash.adoc[f] xref:_under.adoc[g] xref:sub/x.adoc[h]\n"

        val ours = analyze(text).filter { it.code != "asciidoctor" }

        assertEquals(
            listOf(
                "broken-anchor: #nope",
                "broken-link: gone#a",
                "broken-link: _under.adoc",
                "broken-link: sub/x.adoc",
            ),
            shown(text, ours),
        )
        assertEquals("No id #nope in other.adoc", ours.first().message)
    }

    @Test
    fun `a link in a table cell or on a later line of its paragraph is found on its own line`() {
        val table = "|===\n|link:gone.html[a]\n|===\n"
        val paragraph = "first line\nsecond link:gone.html[a] and\nxref:gone.adoc[b]\n"

        assertEquals(listOf("broken-link: gone.html"), shown(table, analyze(table).filter { it.code != "asciidoctor" }))
        assertEquals(
            listOf("broken-link: gone.html", "broken-link: gone.adoc"),
            shown(paragraph, analyze(paragraph).filter { it.code != "asciidoctor" }),
        )
    }

    @Test
    fun `what Asciidoctor renders as text is not checked, an indented paragraph and a constrained passthrough`() {
        val text = "para\n\n indented link:gone.html[x]\n\n+link:gone.html[y]+\n\npass:[link:gone.html[z]]\n"

        assertEquals(emptyList(), analyze(text).filter { it.code != "asciidoctor" })
    }

    @Test
    fun `three slashes are no comment, so a link after them is checked`() {
        val text = "///x link:gone.html[a]\n"

        assertEquals(listOf("broken-link: gone.html"), shown(text, analyze(text)))
    }

    @Test
    fun `an xref to this very file by its name is no missing file, though it is not saved yet`() {
        val text = "[[a]]\n== A\n\nxref:doc.adoc[x] xref:doc.adoc#a[y]\n"

        assertEquals(emptyList(), analyze(text).filter { it.code != "asciidoctor" })
    }

    @Test
    fun `an empty fragment of an xref and a fragment of a link to an AsciiDoc file are not checked for ids`() {
        file("other.adoc", "[[a]]\n== A\n")
        val text = "xref:other.adoc#[a] link:other.adoc#nope[b] image::other.adoc#nope[]\n"

        assertEquals(emptyList(), analyze(text))
    }

    @Test
    fun `an id is looked up as the preview writes it, with its escapes undone`() {
        file("other.adoc", "[[a-b]]\n== A\n")

        assertEquals(emptyList(), analyze("xref:other.adoc#a%2Db[a]\n"))
    }

    @Test
    fun `an internal reference is not a missing file, also when the document's folder is gone`() {
        val text = "link:#id[a] xref:#id[b] xref:#[c] image::#x[]\n"
        val gone = root.resolve("gone/doc.adoc")

        assertEquals(emptyList(), analyze(text, file = gone).filter { it.code != "asciidoctor" })
    }

    @Test
    fun `a target the file system refuses is not reported`() {
        val text = "link:a\u0000b[x] image::a\u0000b.png[] xref:a\u0000b.adoc#c[y]\n"

        assertEquals(emptyList(), analyze(text).filter { it.code != "asciidoctor" })
    }

    @Test
    fun `another file that the engine cannot convert is not checked for ids`() {
        file("other.adoc", "[[a]]\n== A\n")
        val fake = hybrid { throw EngineNotReady() }

        assertEquals(emptyList(), analyze("xref:other.adoc#nope[a]\n", fake).filter { it.code != "asciidoctor" })
    }

    @Test
    fun `a run cancelled from the start converts nothing, though the engine is ready`() {
        val fake = ready(AsciidocProblem(0, SourceSeverity.ERROR, "x"))

        assertEquals(emptyList(), analyze("a", fake, cancelled = { true }))
        assertEquals(emptyList(), fake.calls)
    }

    @Test
    fun `an identical macro that Asciidoctor renders as text is no second finding next to a real link`() {
        val listing = "para link:gone.html[a]\n\n----\nlink:gone.html[b]\n----\n"
        val next = "link:gone.html[a]\n\n+link:gone.html[y]+\n"
        val sameLine = "link:gone.png[a] +image:gone.png[b]+\n"

        assertEquals(1, analyze(listing).count { it.code == "broken-link" })
        assertEquals(1, analyze(next).count { it.code == "broken-link" })
        assertEquals(listOf("Link target not found: gone.png"), analyze(sameLine).map { it.message })
    }

    @Test
    fun `an image of the imagesdir is no match for a link or for a macro that is text`() {
        val withDir = ":imagesdir: img\n\nlink:img/p.png[a] +link:p.png[b]+\n"
        val without = "image:null/p.png[a] +image:p.png[b]+\n"

        assertEquals(1, analyze(withDir).count { it.code == "broken-link" })
        assertEquals(listOf("Image not found: null/p.png"), analyze(without).map { it.message })
    }

    @Test
    fun `an xref in double angle brackets is checked like one with the macro`() {
        file("other.adoc", "[[a]]\n== A\n")
        val text = "<<other.adoc#nope>> <<gone.adoc#a>>\n"

        assertEquals(listOf("broken-anchor: #nope", "broken-link: gone.adoc#a"), shown(text, analyze(text)))
    }

    @Test
    fun `a target that is no valid path is not reported`() {
        assertEquals(emptyList(), analyze("link:a%00b[x]\n"))
    }

    @Test
    fun `a macro that is text is no match for a real link of another value or one further down`() {
        val other = "link:other.html[a] +link:gone.html[b]+\n"
        val before = "+link:gone.html[y]+\n\nlink:gone.html[a]\n"

        assertEquals(listOf("Link target not found: other.html"), analyze(other).map { it.message })
        assertEquals(1, analyze(before).count { it.code == "broken-link" })
    }

    @Test
    fun `an empty fragment in the rendered link is no missing id`() {
        file("other.adoc", "[[a]]\n== A\n")
        val fake = ready()
        fake.answer = { _, _, _ ->
            FakeAsciidocConversions.result("""<p data-line="0"><a href="other.adoc#">x</a></p>""")
        }

        assertEquals(emptyList(), analyze("xref:other.adoc#[x]\n", fake))
    }

    @Test
    fun `with an imagesdir an image macro that is text is no match for another image`() {
        val text = ":imagesdir: img\n\nimage:a.png[x] +image:b.png[y]+\n"

        assertEquals(listOf("Image not found: a.png"), analyze(text).map { it.message })
    }

    @Test
    fun `a macro on a comment line is no link, one after three slashes is`() {
        val comment = "// link:gone.html[a]\n//link:gone.png[b]\n"
        val triple = "///link:gone.html[a]\n"

        assertEquals(emptyList(), analyze(comment))
        assertEquals(listOf("broken-link: gone.html"), shown(triple, analyze(triple)))
    }

    @Test
    fun `a comment line inside a paragraph adds no second link, a line of three slashes does`() {
        val text = "link:gone.html[a]\n//\n// link:gone.html[b]\n///link:gone.html[c]\n"

        assertEquals(
            listOf("broken-link: gone.html", "broken-link: gone.html"),
            shown(text, analyze(text)),
        )
        assertEquals(listOf(0, 3), analyze(text).map { text.substring(0, it.start).count { c -> c == '\n' } })
    }
}
