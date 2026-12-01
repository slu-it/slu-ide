package dev.sluide.editors.intelligence.binding

import dev.sluide.editors.intelligence.AttachedSource
import dev.sluide.editors.intelligence.AttachedStatus
import dev.sluide.editors.intelligence.CompletionSource
import dev.sluide.editors.intelligence.DiagnosticsSourceEntry
import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.FormatAction
import dev.sluide.editors.intelligence.FormatRequest
import dev.sluide.editors.intelligence.FormatSource
import dev.sluide.editors.intelligence.FormatSourceEntry
import dev.sluide.editors.intelligence.FxServers
import dev.sluide.editors.intelligence.HoverSourceEntry
import dev.sluide.editors.intelligence.KeyPathSourceEntry
import dev.sluide.editors.intelligence.PySpec
import dev.sluide.editors.intelligence.StatusSource
import dev.sluide.editors.intelligence.StatusSourceEntry
import dev.sluide.editors.intelligence.awaitTrue
import dev.sluide.editors.intelligence.diagnostics.SourceDiagnosticsFeature
import javafx.beans.property.SimpleObjectProperty
import javafx.beans.value.ChangeListener
import javafx.beans.value.ObservableValue
import javafx.scene.control.MenuItem
import org.eclipse.lsp4j.DidCloseTextDocumentParams
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The attachment of one editor: closed once for good, which closes its binding and the document on the server; the
 * completion of a source attached once while the same source applies.
 */
class EditorAttachmentTest {
    @TempDir
    lateinit var folder: Path

    private val spec = PySpec()
    private lateinit var fx: FxServers

    @AfterEach
    fun close() = fx.close()

    /** The sources whose completion is attached now; a closed handle removes its source. */
    private val attached = mutableListOf<CompletionSource>()

    /** How often a source's completion was attached. */
    private var attaches = 0

    /** The diagnostics sources shown now, by name; a closed handle removes its source. */
    private val diagnosing = mutableListOf<String>()

    /** How often a diagnostics source was attached, and told that the file was renamed. */
    private var diagnosticsAttaches = 0
    private var renamesTold = 0

    /** The key path sources attached now, by name; a closed handle removes its source. */
    private val keyPathing = mutableListOf<String>()

    /** How often a key path source was attached, and told that the file was renamed. */
    private var keyPathAttaches = 0
    private var keyPathRenamesTold = 0

    /** The items a key path source's handle gives the editor's context menu. */
    private var keyPathItems = emptyList<MenuItem>()

    /** The format sources attached now, and how often one was told that the file was renamed. */
    private val formatting = mutableListOf<FormatSourceEntry>()
    private var formatRenamesTold = 0

    /** The items a format source's handle gives the editor's context menu. */
    private var formatItems = emptyList<MenuItem>()

    /** The hover sources attached now, and how often one was told that the file was renamed. */
    private val hovering = mutableListOf<HoverSourceEntry>()
    private var hoverRenamesTold = 0

    /** The status sources attached now, how often one was told of a rename, and how often to keep its item last. */
    private val statusing = mutableListOf<StatusSourceEntry>()
    private var statusRenamesTold = 0
    private var keptLast = 0

    private fun attachment(
        editor: FakeCodeEditor,
        sourceFor: (Path) -> CompletionSource? = { null },
        diagnosticsFor: (Path) -> DiagnosticsSourceEntry? = { null },
        keyPathsFor: (Path) -> KeyPathSourceEntry? = { null },
        formatsFor: (Path) -> FormatSourceEntry? = { null },
        hoversFor: (Path) -> HoverSourceEntry? = { null },
        statusesFor: (Path) -> StatusSourceEntry? = { null },
        closed: () -> Unit,
    ) = EditorAttachment(editor, fx.servers, emptyList(), { null }, { emptyList() }, sourceFor, { _, source ->
        attached += source
        attaches++
        AutoCloseable { attached -= source }
    }, diagnosticsFor, { _, entry ->
        diagnosing += entry.name
        diagnosticsAttaches++
        object : AttachedSource {
            override fun fileChanged() {
                renamesTold++
            }

            override fun menuItems() = emptyList<MenuItem>()

            override fun close() {
                diagnosing -= entry.name
            }
        }
    }, keyPathsFor, { _, entry ->
        keyPathing += entry.name
        keyPathAttaches++
        object : AttachedSource {
            override fun fileChanged() {
                keyPathRenamesTold++
            }

            override fun menuItems() = keyPathItems

            override fun close() {
                keyPathing -= entry.name
            }
        }
    }, formatsFor, { _, entry ->
        formatting += entry
        object : AttachedSource {
            override fun fileChanged() {
                formatRenamesTold++
            }

            override fun menuItems() = formatItems

            override fun close() {
                formatting -= entry
            }
        }
    }, hoversFor, { _, entry ->
        hovering += entry
        object : AttachedSource {
            override fun fileChanged() {
                hoverRenamesTold++
            }

            override fun menuItems() = emptyList<MenuItem>()

            override fun close() {
                hovering -= entry
            }
        }
    }, statusesFor, { _, entry ->
        statusing += entry
        object : AttachedStatus {
            override fun keepLast() {
                keptLast++
            }

            override fun fileChanged() {
                statusRenamesTold++
            }

            override fun menuItems() = emptyList<MenuItem>()

            override fun close() {
                statusing -= entry
            }
        }
    }, { null }, { _, _ -> error("no symbol source applies") }, closed)

    @Test
    fun `a rename or a change of the sources keeps the completion of the same source, another source replaces it`() {
        fx = FxServers(folder, spec)
        val jsh = CompletionSource { _, _ -> null }
        val other = CompletionSource { _, _ -> null }
        val editor = FakeCodeEditor(folder.resolve("a.jsh"), "x")
        val attachment =
            fx.onFx { attachment(editor, { if (it.toString().endsWith(".jsh")) jsh else other }) {} }
        assertEquals(listOf(jsh), attached)

        fx.onFx {
            editor.fileProperty.set(folder.resolve("b.jsh"))
            attachment.sourcesChanged()
        }
        assertEquals(listOf(jsh), attached)
        assertEquals(1, attaches, "attached once")

        fx.onFx { editor.fileProperty.set(folder.resolve("b.txt")) }
        assertEquals(listOf(other), attached)
        assertEquals(2, attaches)
    }

    @Test
    fun `a closed attachment attaches no source when the sources change`() {
        fx = FxServers(folder, spec)
        val jsh = CompletionSource { _, _ -> null }
        val other = CompletionSource { _, _ -> null }
        val editor = FakeCodeEditor(folder.resolve("a.jsh"), "x")
        val attachment =
            fx.onFx { attachment(editor, { if (it.toString().endsWith(".jsh")) jsh else other }) {} }

        fx.onFx {
            attachment.close()
            editor.fileProperty.set(folder.resolve("a.txt"))
            attachment.sourcesChanged()
        }

        assertEquals(emptyList(), attached)
        assertEquals(1, attaches)
    }

    private val json = DiagnosticsSourceEntry({ it.toString().endsWith(".json") }, "JSON") { _, _, _ -> emptyList() }

    @Test
    fun `a diagnostics source shows while the file applies and no server serves it, told of renames it stays for`() {
        fx = FxServers(folder, spec)
        val editor = FakeCodeEditor(folder.resolve("a.json"), "{}")
        val attachment =
            fx.onFx {
                attachment(editor, diagnosticsFor = { path ->
                    json.takeIf { json.appliesTo(path) }
                }) {}
            }
        assertEquals(listOf("JSON"), diagnosing)

        fx.onFx { editor.fileProperty.set(folder.resolve("a.py")) }
        assertEquals(emptyList(), diagnosing, "a served file asks its server")
        assertNotNull(fx.onFx { attachment.binding })

        fx.onFx { editor.fileProperty.set(folder.resolve("a.json")) }
        assertEquals(listOf("JSON"), diagnosing)
        assertEquals(0, renamesTold, "attached anew, nothing to tell")
        fx.onFx { editor.fileProperty.set(folder.resolve("b.json")) }
        assertEquals(listOf("JSON"), diagnosing, "the same source stays")
        assertEquals(2, diagnosticsAttaches, "attached again only after the served file")
        assertEquals(1, renamesTold, "and is told the new name")
        fx.onFx { attachment.sourcesChanged() }
        assertEquals(1, renamesTold, "the sources changing renames nothing")

        fx.onFx { editor.fileProperty.set(folder.resolve("b.txt")) }
        assertEquals(emptyList(), diagnosing, "no source applies")
    }

    @Test
    fun `the editor's one menu provider adds Show Quick Fixes while a diagnostics source is attached`() {
        fx = FxServers(folder, spec)
        val editor = FakeCodeEditor(folder.resolve("a.json"), "{}")
        val feature = SourceDiagnosticsFeature({}, Runnable::run, { _, _ -> AutoCloseable {} })
        var registered: DiagnosticsSourceEntry? = null
        val attachment =
            fx.onFx {
                EditorAttachment(
                    editor,
                    fx.servers,
                    emptyList(),
                    { null },
                    { emptyList() },
                    { null },
                    { _, _ -> AutoCloseable {} },
                    { registered },
                    { target, entry -> feature.attach(target, entry.name, entry.source) },
                    { null },
                    { _, _ -> error("no key path source applies") },
                    { null },
                    { _, _ -> error("no format source applies") },
                    { null },
                    { _, _ -> error("no hover source applies") },
                    { null },
                    { _, _ -> error("no status source applies") },
                    { null },
                    { _, _ -> error("no symbol source applies") },
                    {},
                )
            }
        assertEquals(emptyList(), fx.onFx { editor.menuItems().map { it.text } })

        registered = json
        fx.onFx { attachment.sourcesChanged() }
        assertEquals(listOf("Show Quick Fixes"), fx.onFx { editor.menuItems().map { it.text } })

        registered = null
        fx.onFx { attachment.sourcesChanged() }
        assertEquals(emptyList(), fx.onFx { editor.menuItems().map { it.text } })
    }

    @Test
    fun `a diagnostics source registered or removed later is shown or taken away, and closing takes it away`() {
        fx = FxServers(folder, spec)
        val editor = FakeCodeEditor(folder.resolve("a.json"), "{}")
        var registered: DiagnosticsSourceEntry? = null
        val attachment = fx.onFx { attachment(editor, diagnosticsFor = { registered }) {} }
        assertEquals(emptyList(), diagnosing)

        registered = json
        fx.onFx { attachment.sourcesChanged() }
        assertEquals(listOf("JSON"), diagnosing)

        registered = null
        fx.onFx { attachment.sourcesChanged() }
        assertEquals(emptyList(), diagnosing)

        registered = json
        fx.onFx {
            attachment.sourcesChanged()
            attachment.close()
        }
        assertEquals(emptyList(), diagnosing)
    }

    private val yaml = KeyPathSourceEntry({ it.toString().endsWith(".yaml") }, "YAML") { _, _, _ -> null }

    @Test
    fun `a key path source attaches while the file applies and no server serves it, told of renames it stays for`() {
        fx = FxServers(folder, spec)
        val editor = FakeCodeEditor(folder.resolve("a.yaml"), "a: 1")
        val attachment =
            fx.onFx { attachment(editor, keyPathsFor = { path -> yaml.takeIf { yaml.appliesTo(path) } }) {} }
        assertEquals(listOf("YAML"), keyPathing)

        fx.onFx { editor.fileProperty.set(folder.resolve("a.py")) }
        assertEquals(emptyList(), keyPathing, "a served file has none")

        fx.onFx { editor.fileProperty.set(folder.resolve("a.yaml")) }
        fx.onFx { editor.fileProperty.set(folder.resolve("b.yaml")) }
        assertEquals(listOf("YAML"), keyPathing, "the same source stays")
        assertEquals(2, keyPathAttaches, "attached again only after the served file")
        assertEquals(1, keyPathRenamesTold, "and is told the new name")
        fx.onFx { attachment.sourcesChanged() }
        assertEquals(1, keyPathRenamesTold, "the sources changing renames nothing")

        fx.onFx { editor.fileProperty.set(folder.resolve("b.txt")) }
        assertEquals(emptyList(), keyPathing, "no source applies")

        fx.onFx { editor.fileProperty.set(folder.resolve("c.yaml")) }
        fx.onFx { attachment.close() }
        assertEquals(emptyList(), keyPathing, "closing takes it away")
    }

    @Test
    fun `the editor's one menu provider adds the items of the key path source while it is attached`() {
        fx = FxServers(folder, spec)
        val editor = FakeCodeEditor(folder.resolve("a.yaml"), "a: 1")
        keyPathItems = listOf(MenuItem("Copy YAML Path"))
        var registered: KeyPathSourceEntry? = yaml
        val attachment = fx.onFx { attachment(editor, keyPathsFor = { registered }) {} }
        assertEquals(listOf("Copy YAML Path"), fx.onFx { editor.menuItems().map { it.text } })

        registered = null
        fx.onFx { attachment.sourcesChanged() }

        assertEquals(emptyList(), fx.onFx { editor.menuItems().map { it.text } })
    }

    private val format =
        FormatSourceEntry(
            { it.toString().endsWith(".yaml") },
            object : FormatSource {
                override val actions = listOf(FormatAction.REFORMAT)

                override fun format(
                    file: Path,
                    action: FormatAction,
                    request: FormatRequest,
                    cancelled: () -> Boolean,
                ) = null
            },
        )

    @Test
    fun `a format source attaches while the file applies and no server serves it, told of renames it stays for`() {
        fx = FxServers(folder, spec)
        val editor = FakeCodeEditor(folder.resolve("a.yaml"), "a: 1")
        val attachment =
            fx.onFx { attachment(editor, formatsFor = { path -> format.takeIf { format.appliesTo(path) } }) {} }
        assertEquals(listOf(format), formatting)

        fx.onFx { editor.fileProperty.set(folder.resolve("a.py")) }
        assertEquals(emptyList(), formatting, "a served file has none")

        fx.onFx { editor.fileProperty.set(folder.resolve("a.yaml")) }
        fx.onFx { editor.fileProperty.set(folder.resolve("b.yaml")) }
        assertEquals(listOf(format), formatting, "the same source stays")
        assertEquals(1, formatRenamesTold, "and is told the new name")

        fx.onFx { editor.fileProperty.set(folder.resolve("b.txt")) }
        assertEquals(emptyList(), formatting, "no source applies")

        fx.onFx { editor.fileProperty.set(folder.resolve("c.yaml")) }
        fx.onFx { attachment.close() }
        assertEquals(emptyList(), formatting, "closing takes it away")
    }

    private val hover = HoverSourceEntry({ it.toString().endsWith(".yaml") }) { _, _, _, _ -> null }

    @Test
    fun `a hover source attaches while the file applies and no server serves it, told of renames it stays for`() {
        fx = FxServers(folder, spec)
        val editor = FakeCodeEditor(folder.resolve("a.yaml"), "a: 1")
        val attachment =
            fx.onFx { attachment(editor, hoversFor = { path -> hover.takeIf { hover.appliesTo(path) } }) {} }
        assertEquals(listOf(hover), hovering)

        fx.onFx { editor.fileProperty.set(folder.resolve("a.py")) }
        assertEquals(emptyList(), hovering, "a served file has none")

        fx.onFx { editor.fileProperty.set(folder.resolve("a.yaml")) }
        fx.onFx { editor.fileProperty.set(folder.resolve("b.yaml")) }
        assertEquals(listOf(hover), hovering, "the same source stays")
        assertEquals(1, hoverRenamesTold, "and is told the new name")

        fx.onFx { editor.fileProperty.set(folder.resolve("b.txt")) }
        assertEquals(emptyList(), hovering, "no source applies")

        fx.onFx { editor.fileProperty.set(folder.resolve("c.yaml")) }
        fx.onFx { attachment.close() }
        assertEquals(emptyList(), hovering, "closing takes it away")
    }

    private val status =
        StatusSourceEntry(
            { it.toString().endsWith(".yaml") },
            object : StatusSource {
                override fun status(
                    file: Path,
                    text: String,
                    cancelled: () -> Boolean,
                ) = null
            },
        )

    @Test
    fun `a status source attaches while the file applies and no server serves it, told of renames it stays for`() {
        fx = FxServers(folder, spec)
        val editor = FakeCodeEditor(folder.resolve("a.yaml"), "a: 1")
        val attachment =
            fx.onFx { attachment(editor, statusesFor = { path -> status.takeIf { status.appliesTo(path) } }) {} }
        assertEquals(listOf(status), statusing)

        fx.onFx { editor.fileProperty.set(folder.resolve("a.py")) }
        assertEquals(emptyList(), statusing, "a served file has none")

        fx.onFx { editor.fileProperty.set(folder.resolve("a.yaml")) }
        fx.onFx { editor.fileProperty.set(folder.resolve("b.yaml")) }
        assertEquals(listOf(status), statusing, "the same source stays")
        assertEquals(1, statusRenamesTold, "and is told the new name")

        fx.onFx { editor.fileProperty.set(folder.resolve("b.txt")) }
        assertEquals(emptyList(), statusing, "no source applies")

        fx.onFx { editor.fileProperty.set(folder.resolve("c.yaml")) }
        fx.onFx { attachment.close() }
        assertEquals(emptyList(), statusing, "closing takes it away")
    }

    @Test
    fun `the status item is kept behind the key path crumbs each time a key path source attaches anew`() {
        fx = FxServers(folder, spec)
        val editor = FakeCodeEditor(folder.resolve("a.yaml"), "a: 1")
        var keyPaths: KeyPathSourceEntry? = null
        val attachment = fx.onFx { attachment(editor, keyPathsFor = { keyPaths }, statusesFor = { status }) {} }
        assertEquals(0, keptLast, "attached after the key paths' turn")

        keyPaths = yaml
        fx.onFx { attachment.sourcesChanged() }
        assertEquals(1, keptLast, "the crumbs came after it")
        fx.onFx { editor.fileProperty.set(folder.resolve("b.yaml")) }
        assertEquals(1, keptLast, "the same crumbs stay where they are")
        keyPaths = null
        fx.onFx { attachment.sourcesChanged() }
        assertEquals(1, keptLast, "crumbs taken away leave the item where it is")
    }

    @Test
    fun `the editor's one menu provider adds the format items after the key path items while attached`() {
        fx = FxServers(folder, spec)
        val editor = FakeCodeEditor(folder.resolve("a.yaml"), "a: 1")
        formatItems = listOf(MenuItem("Reformat File"))
        keyPathItems = listOf(MenuItem("Copy YAML Path"))
        var formats: FormatSourceEntry? = format
        val attachment = fx.onFx { attachment(editor, keyPathsFor = { yaml }, formatsFor = { formats }) {} }
        assertEquals(listOf("Copy YAML Path", "Reformat File"), fx.onFx { editor.menuItems().map { it.text } })

        formats = null
        fx.onFx { attachment.sourcesChanged() }

        assertEquals(listOf("Copy YAML Path"), fx.onFx { editor.menuItems().map { it.text } })
    }

    @Test
    fun `closing unbinds the editor, tells the owner once and ignores later renames`() {
        fx = FxServers(folder, spec)
        val server = fx.fake.awaitRunning(spec)
        val editor = FakeCodeEditor(folder.resolve("a.py"), "x")
        var closed = 0
        val attachment =
            fx.onFx { attachment(editor) { closed++ } }
        val binding = assertNotNull(fx.onFx { attachment.binding })

        fx.onFx {
            attachment.close()
            attachment.close()
        }

        assertEquals(1, closed, "told once")
        assertTrue(binding.isClosed)
        assertNull(fx.onFx { attachment.binding })
        awaitTrue("the document was closed on the server") {
            server.documentNotifications.filterIsInstance<DidCloseTextDocumentParams>().size == 1
        }
        fx.onFx { editor.fileProperty.set(folder.resolve("b.py")) }
        assertNull(fx.onFx { attachment.binding }, "a renamed editor of a closed attachment is not bound again")
    }

    @Test
    fun `an editor of a file no server serves has no binding, and closing it only tells the owner`() {
        fx = FxServers(folder, spec)
        val editor = FakeCodeEditor(folder.resolve("notes.txt"), "x")
        var closed = 0
        val attachment =
            fx.onFx { attachment(editor) { closed++ } }
        assertNull(fx.onFx { attachment.binding })

        fx.onFx { attachment.close() }

        assertEquals(1, closed)
    }

    /** A file property that counts its listeners, to see that closing the attachment let go of it. */
    private class CountingFile(
        initial: Path,
    ) : SimpleObjectProperty<Path>(initial) {
        var listeners = 0

        override fun addListener(listener: ChangeListener<in Path>) {
            listeners++
            super.addListener(listener)
        }

        override fun removeListener(listener: ChangeListener<in Path>) {
            listeners--
            super.removeListener(listener)
        }
    }

    @Test
    fun `closing lets go of the editor's file property`() {
        fx = FxServers(folder, spec)
        val file = CountingFile(folder.resolve("a.py"))
        val editor =
            object : FakeCodeEditor(folder.resolve("a.py"), "x") {
                override val file: ObservableValue<Path> = file
            }
        val attachment = fx.onFx { attachment(editor) {} }
        assertEquals(1, file.listeners, "the attachment follows the file")

        fx.onFx { attachment.close() }

        assertEquals(0, file.listeners)
    }
}
