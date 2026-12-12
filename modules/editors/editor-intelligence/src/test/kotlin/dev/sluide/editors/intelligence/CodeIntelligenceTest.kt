package dev.sluide.editors.intelligence

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.binding.BindingFeature
import dev.sluide.editors.intelligence.binding.SourcePosition
import dev.sluide.editors.intelligence.completion.CompletionFeature
import dev.sluide.editors.intelligence.diagnostics.DiagnosticsFeature
import dev.sluide.editors.intelligence.diagnostics.EditorDiagnostics
import dev.sluide.editors.intelligence.diagnostics.SourceDiagnosticsFeature
import dev.sluide.editors.intelligence.keypath.KeyPathEditors
import dev.sluide.editors.intelligence.keypath.KeyPathFeature
import dev.sluide.editors.intelligence.keypath.KeyPathShown
import dev.sluide.editors.intelligence.keypath.KeyPathStatus
import dev.sluide.editors.intelligence.status.StatusFeature
import dev.sluide.editors.intelligence.status.StatusView
import dev.sluide.editors.intelligence.ui.CaretOverlays
import dev.sluide.editors.intelligence.ui.SourceHoverFeature
import dev.sluide.languageservers.ServerAvailability
import dev.sluide.languageservers.ServerState
import javafx.collections.FXCollections
import javafx.scene.Group
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.Collections
import java.util.concurrent.CompletableFuture
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration

/**
 * The window's code intelligence and the installers: a changed command restarts a server that was started, an
 * installer that becomes ready starts the server of bound editors, and a new binding retries a server that was missing.
 * Completion sources reach the editors no server serves, following renames and the source's handle.
 */
class CodeIntelligenceTest {
    @TempDir
    lateinit var folder: Path

    /** The subscriptions an extended editor keeps for good: F2 and Shift+F2 of Next and Previous Problem. */
    private val problemKeys = 2

    private lateinit var fx: FxServers

    @AfterEach
    fun close() = fx.close()

    private fun intelligence(spec: PySpec): CodeIntelligence {
        fx = FxServers(folder, spec)
        return fx.onFx { CodeIntelligence(fx.servers, FXCollections.observableSet()) { emptyList() } }
    }

    /** The editors and carets the [source] was asked at; it never answers. */
    private val sourceCalls: MutableList<Pair<ExtensibleCodeEditor, Int>> =
        Collections.synchronizedList(
            mutableListOf(),
        )
    private val source =
        CompletionSource { editor, caret ->
            sourceCalls += editor to caret
            CompletableFuture()
        }

    /** Code intelligence with completion from the server and from sources, its delays never running. */
    private fun completing(spec: PySpec): CodeIntelligence {
        fx = FxServers(folder, spec) { FeatureServer() }
        val timers = TestTimers()
        return fx.onFx {
            CodeIntelligence(
                fx.servers,
                FXCollections.observableSet(),
                CompletionFeature(schedule = timers::schedule, dispatch = fx::dispatch),
            ) { listOf(CompletionFeature(schedule = timers::schedule)) }
        }
    }

    /** An editor of [name] with [text], the caret at its end. */
    private fun editor(
        name: String,
        text: String,
    ) = FakeCodeEditor(folder.resolve(name), text).apply { moveCaret(text.length) }

    private fun state(spec: PySpec) = fx.onFx { fx.servers.state(spec).value }

    /** A schedule whose delays never end, for features whose delays a test does not need. */
    private val delaysNeverRun: (Duration, () -> Unit) -> AutoCloseable = { _, _ -> AutoCloseable {} }

    /** Analyses at once on the FX thread, its result too; its delays never run. */
    private fun sourceDiagnostics() = SourceDiagnosticsFeature(Runnable::run, Runnable::run, delaysNeverRun)

    /** Code intelligence whose bindings get [features], with diagnostics from sources analysing at once. */
    private fun diagnosing(
        spec: PySpec,
        features: () -> List<BindingFeature> = { emptyList() },
    ): CodeIntelligence {
        fx = FxServers(folder, spec)
        return fx.onFx {
            CodeIntelligence(fx.servers, FXCollections.observableSet(), CompletionFeature(), sourceDiagnostics()) {
                features()
            }
        }
    }

    /** A diagnostics source with one error on the first character. */
    private val firstChar = DiagnosticsSource { _, _, _ -> listOf(SourceDiagnostic(0, 1, SourceSeverity.ERROR, "m")) }

    /** The source names of the diagnostics [editor] shows, `null` while it has no diagnostics owner. */
    private fun shownBy(editor: ExtensibleCodeEditor): List<String?>? =
        fx.onFx { EditorDiagnostics.ownerOf(editor)?.diagnostics()?.map { it.diagnostic.source } }

    @Test
    fun `a changed command restarts the server only once it was started`() {
        val installer = FakeInstaller(ServerAvailability.Ready)
        val spec = PySpec(installer)
        intelligence(spec)

        fx.onFx { installer.commandChanged() }
        // Nothing to wait for: a start would reach the fake starter within milliseconds.
        Thread.sleep(200)
        assertEquals(ServerState.Stopped, state(spec), "a server never started stays stopped")
        assertEquals(0, fx.fake.started.size)

        fx.fake.awaitRunning(spec)
        fx.onFx { installer.commandChanged() }
        awaitTrue("restarted") { fx.fake.started.size == 2 }
    }

    @Test
    fun `an installer that becomes ready starts the server of a bound editor, not of a closed one`() {
        val installer = FakeInstaller(ServerAvailability.Missing(1))
        val spec = PySpec(installer)
        val intelligence = intelligence(spec)
        val states = mutableListOf<ServerState>()
        fx.onFx { fx.servers.state(spec).subscribe { _, now -> states += now } }
        val handle = fx.onFx { intelligence.extend(FakeCodeEditor(folder.resolve("a.py"), "")) }
        awaitTrue("unavailable") { fx.onFx { states.count { it == ServerState.Unavailable } } == 1 }

        fx.onFx { handle?.close() }
        fx.onFx { installer.availability.set(ServerAvailability.Ready) }
        // Nothing to wait for: a start would reach the fake starter within milliseconds.
        Thread.sleep(200)
        assertEquals(ServerState.Unavailable, state(spec), "no editor is bound")
        assertEquals(0, fx.fake.started.size)

        fx.onFx { installer.availability.set(ServerAvailability.Installing(0.5)) }
        fx.onFx { intelligence.extend(FakeCodeEditor(folder.resolve("b.py"), "")) }
        // The binding's own start found no command; only the installer turning ready starts the server now.
        awaitTrue("unavailable again") { fx.onFx { states.count { it == ServerState.Unavailable } } == 2 }
        fx.onFx { installer.availability.set(ServerAvailability.Ready) }
        awaitTrue("running") { state(spec) == ServerState.Running }
    }

    @Test
    fun `a new binding starts a server that was missing when the last editor bound`() {
        val installer = FakeInstaller(ServerAvailability.Missing(1))
        val spec = PySpec(installer)
        val intelligence = intelligence(spec)
        val handle = fx.onFx { intelligence.extend(FakeCodeEditor(folder.resolve("a.py"), "")) }
        awaitTrue("unavailable") { state(spec) == ServerState.Unavailable }
        fx.onFx { handle?.close() }
        // Installed while no editor was bound (Settings): nothing starts until an editor binds.
        fx.onFx { installer.availability.set(ServerAvailability.Ready) }

        fx.onFx { intelligence.extend(FakeCodeEditor(folder.resolve("b.py"), "")) }
        awaitTrue("running") { state(spec) == ServerState.Running }
    }

    @Test
    fun `closing unbinds every editor and extends none afterwards`() {
        val spec = PySpec()
        val intelligence = intelligence(spec)
        val editor = FakeCodeEditor(folder.resolve("a.py"), "")
        fx.onFx { intelligence.extend(editor) }
        fx.onFx { intelligence.close() }
        assertEquals(emptySet(), fx.onFx { intelligence.attached })
        assertEquals(0, editor.subscribed)
        val late = FakeCodeEditor(folder.resolve("b.py"), "")
        assertNull(fx.onFx { intelligence.extend(late) })
        assertEquals(0, late.subscribed)
    }

    @Test
    fun `a diagnostics source reaches the editors no server serves, the first registered that applies, live`() {
        val spec = PySpec()
        val intelligence = diagnosing(spec)
        val py = editor("a.py", "x")
        val json = editor("a.json", "{")
        val txt = editor("a.txt", "t")
        fx.onFx { listOf(py, json, txt).forEach { intelligence.extend(it) } }

        val first = fx.onFx { intelligence.addDiagnosticsSource({ it.toString().endsWith(".json") }, "A", firstChar) }
        assertEquals(listOf("A"), shownBy(json))
        assertNull(shownBy(txt))

        val second = fx.onFx { intelligence.addDiagnosticsSource({ true }, "B", firstChar) }
        assertEquals(listOf("A"), shownBy(json), "the first registered wins")
        assertEquals(listOf("B"), shownBy(txt))
        assertNull(shownBy(py), "a served file asks its server only")

        fx.onFx { first.close() }
        assertEquals(listOf("B"), shownBy(json))

        fx.onFx { second.close() }
        assertNull(shownBy(json))
        assertNull(shownBy(txt))
    }

    /** Code intelligence with diagnostics and hover sections from sources, asked at once on the FX thread. */
    private fun hovering(spec: PySpec): CodeIntelligence {
        fx = FxServers(folder, spec)
        return fx.onFx {
            CodeIntelligence(
                fx.servers,
                FXCollections.observableSet(),
                CompletionFeature(),
                sourceDiagnostics(),
                hovers = SourceHoverFeature(Runnable::run, Runnable::run, { Group() }),
            ) { emptyList() }
        }
    }

    /** The names of the hover sources asked, in order; none answers. */
    private val hoversAsked: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private fun hoverSource(name: String) =
        HoverSource { _, _, _, _ ->
            hoversAsked += name
            null
        }

    /** The hover sources [editor]'s hover asks at its first character, as F1 there would. */
    private fun hoverAsks(editor: ExtensibleCodeEditor): List<String> {
        hoversAsked.clear()
        fx.onFx { EditorDiagnostics.showHoverAt(editor, 0) }
        return hoversAsked.toList()
    }

    @Test
    fun `a hover source reaches the editors no server serves, the first registered that applies, live`() {
        val intelligence = hovering(PySpec())
        val py = editor("a.py", "x")
        val json = editor("a.json", "{}")
        val txt = editor("a.txt", "t")
        fx.onFx { listOf(py, json, txt).forEach { intelligence.extend(it) } }

        val first = fx.onFx { intelligence.addHoverSource({ it.toString().endsWith(".json") }, hoverSource("A")) }
        assertEquals(listOf("A"), hoverAsks(json))
        assertEquals(emptyList(), hoverAsks(txt))

        val second = fx.onFx { intelligence.addHoverSource({ true }, hoverSource("B")) }
        assertEquals(listOf("A"), hoverAsks(json), "the first registered wins")
        assertEquals(listOf("B"), hoverAsks(txt))
        assertEquals(emptyList(), hoverAsks(py), "a served file asks its server only")

        fx.onFx { first.close() }
        assertEquals(listOf("B"), hoverAsks(json))

        fx.onFx { second.close() }
        assertEquals(emptyList(), hoverAsks(json))
        assertEquals(emptyList(), fx.onFx { json.featureKeyBindings.toList() }, "no hover popup is left")
    }

    @Test
    fun `an editor's diagnostics source and hover source share its one hover popup, whichever comes and goes first`() {
        val intelligence = hovering(PySpec())
        val json = editor("a.json", "{}")
        fx.onFx { intelligence.extend(json) }

        fx.onFx { intelligence.addHoverSource({ true }, hoverSource("A")) }
        val diagnostics = fx.onFx { intelligence.addDiagnosticsSource({ true }, "JSON", firstChar) }
        assertEquals(1, fx.onFx { json.keyBindings.count { it == KeyCodeCombination(KeyCode.F1) } }, "one popup")

        fx.onFx { diagnostics.close() }
        assertEquals(listOf("A"), hoverAsks(json), "the hover stays with the hover source")
    }

    /** The label each editor's status view shows now, `null` for hidden; no entry once its view closed. */
    private val statusShown: MutableMap<ExtensibleCodeEditor, String?> = Collections.synchronizedMap(HashMap())

    /** Code intelligence with the status of sources run at once on the FX thread, shown in [statusShown]. */
    private fun statusing(spec: PySpec): CodeIntelligence {
        fx = FxServers(folder, spec)
        val feature =
            StatusFeature(Runnable::run, Runnable::run, delaysNeverRun) { editor ->
                object : StatusView {
                    override fun show(status: SourceStatus?) {
                        statusShown[editor] = status?.label
                    }

                    override fun close() {
                        statusShown.remove(editor)
                    }
                }
            }
        return fx.onFx {
            CodeIntelligence(fx.servers, FXCollections.observableSet(), statuses = feature) { emptyList() }
        }
    }

    @Test
    fun `refreshing a file runs its editors' diagnostics, status and hover sources again at once, not the others'`() {
        fx = FxServers(folder, PySpec())
        val runs = Collections.synchronizedList(mutableListOf<String>())
        val statuses =
            StatusFeature(Runnable::run, Runnable::run, delaysNeverRun) {
                object : StatusView {
                    override fun show(status: SourceStatus?) {}

                    override fun close() {}
                }
            }
        val intelligence =
            fx.onFx {
                CodeIntelligence(
                    fx.servers,
                    FXCollections.observableSet(),
                    CompletionFeature(),
                    sourceDiagnostics(),
                    statuses = statuses,
                    hovers = SourceHoverFeature(Runnable::run, Runnable::run, { Group() }),
                ) { emptyList() }
            }
        val a = editor("a.json", "{}")
        val b = editor("b.json", "{}")
        val txt = editor("t.txt", "t")
        val json = { file: Path -> file.toString().endsWith(".json") }
        fx.onFx {
            listOf(a, b, txt).forEach { intelligence.extend(it) }
            intelligence.addDiagnosticsSource(json, "JSON") { file, _, _ ->
                runs += "diagnostics ${file.fileName}"
                emptyList()
            }
            intelligence.addStatusSource(
                json,
                object : StatusSource {
                    override fun status(
                        file: Path,
                        text: String,
                        cancelled: () -> Boolean,
                    ): SourceStatus? {
                        runs += "status ${file.fileName}"
                        return null
                    }
                },
            )
            intelligence.addHoverSource(json) { file, _, _, _ ->
                runs += "hover ${file.fileName}"
                null
            }
            EditorDiagnostics.showHoverAt(a, 0)
        }
        runs.clear()

        fx.onFx { intelligence.refreshSources(folder.resolve("x/../a.json")) }
        fx.onFx { intelligence.refreshSources(folder.resolve("t.txt")) }

        assertEquals(listOf("diagnostics a.json", "status a.json", "hover a.json"), runs.toList(), "none for t.txt")
    }

    /** A status source labelling every text [name]. */
    private fun statusSource(name: String) =
        object : StatusSource {
            override fun status(
                file: Path,
                text: String,
                cancelled: () -> Boolean,
            ) = SourceStatus(name, null, emptyList(), null)
        }

    @Test
    fun `a status source reaches the editors no server serves, the first registered that applies, live`() {
        val intelligence = statusing(PySpec())
        val py = editor("a.py", "x")
        val json = editor("a.json", "{}")
        val txt = editor("a.txt", "t")
        fx.onFx { listOf(py, json, txt).forEach { intelligence.extend(it) } }

        val first = fx.onFx { intelligence.addStatusSource({ it.toString().endsWith(".json") }, statusSource("A")) }
        assertEquals("A", statusShown[json])
        assertFalse(statusShown.containsKey(txt))

        val second = fx.onFx { intelligence.addStatusSource({ true }, statusSource("B")) }
        assertEquals("A", statusShown[json], "the first registered wins")
        assertEquals("B", statusShown[txt])
        assertFalse(statusShown.containsKey(py), "a served file has none")

        fx.onFx { first.close() }
        assertEquals("B", statusShown[json])

        fx.onFx { second.close() }
        assertEquals(emptyMap(), statusShown.toMap())
    }

    /**
     * Code intelligence with key paths from sources indexing at once on the FX thread, shown nowhere; its delays never
     * run.
     */
    private fun keyPathing(spec: PySpec): CodeIntelligence {
        fx = FxServers(folder, spec)
        return anotherKeyPathing()
    }

    /** Another window's code intelligence over the servers of [keyPathing], built the same way. */
    private fun anotherKeyPathing(): CodeIntelligence =
        fx.onFx {
            CodeIntelligence(
                fx.servers,
                FXCollections.observableSet(),
                CompletionFeature(),
                sourceDiagnostics(),
                KeyPathFeature(Runnable::run, Runnable::run, delaysNeverRun) { _, _, _ -> NoStatus },
            ) { emptyList() }
        }

    /** The name of the key path source attached to [editor], `null` for none. */
    private fun keyPathsOf(editor: ExtensibleCodeEditor): String? = fx.onFx { KeyPathEditors.of(editor)?.name }

    /** A key path status that shows nothing: the real one is a control, which needs the FX toolkit. */
    private object NoStatus : KeyPathStatus {
        override fun show(shown: KeyPathShown) {}

        override fun close() {}
    }

    /** An index without nodes. */
    private object Empty : KeyPathLookup {
        override fun at(offset: Int): KeyPathPlace? = null

        override fun find(
            query: String,
            near: Int,
        ): KeyPathTarget = KeyPathTarget.NotFound(query)
    }

    @Test
    fun `a key path source reaches the editors no server serves, the first registered that applies, live`() {
        val intelligence = keyPathing(PySpec())
        val py = editor("a.py", "x")
        val json = editor("a.json", "{}")
        val txt = editor("a.txt", "t")
        fx.onFx { listOf(py, json, txt).forEach { intelligence.extend(it) } }
        val indexed = Collections.synchronizedList(mutableListOf<Path>())
        val source =
            KeyPathSource { file, _, _ ->
                indexed.add(file)
                Empty
            }

        val first = fx.onFx { intelligence.addKeyPathSource({ it.toString().endsWith(".json") }, "JSON", source) }
        assertEquals("JSON", keyPathsOf(json))
        assertNull(keyPathsOf(txt))

        val second = fx.onFx { intelligence.addKeyPathSource({ true }, "YAML", source) }
        assertEquals("JSON", keyPathsOf(json), "the first registered wins")
        assertEquals("YAML", keyPathsOf(txt))
        assertNull(keyPathsOf(py), "a served file has none")

        fx.onFx { json.fileProperty.set(folder.resolve("b.json")) }
        assertEquals(folder.resolve("b.json"), indexed.last(), "a rename the source stays for indexes again")

        fx.onFx { first.close() }
        assertEquals("YAML", keyPathsOf(json))

        fx.onFx { second.close() }
        assertNull(keyPathsOf(json))
        assertNull(keyPathsOf(txt))
    }

    @Test
    fun `a crumb's jump is recorded in the window's history, and closing the window takes the key paths away`() {
        val intelligence = keyPathing(PySpec())
        val before = fx.onFx { KeyPathEditors.size }
        val overlaysBefore = fx.onFx { CaretOverlays.editorCount }
        val json = editor("a.json", "{\"a\": 1}")
        fx.onFx {
            intelligence.addKeyPathSource({ true }, "JSON") { _, _, _ -> Empty }
            intelligence.extend(json)
        }

        assertEquals(true, fx.onFx { KeyPathEditors.of(json)?.jump(KeyPathCrumb("a", 1)) })

        val file = folder.resolve("a.json")
        assertEquals(listOf(SourcePosition(file, 0, 8)), fx.onFx { intelligence.history.places.first })
        assertEquals(before + 1, fx.onFx { KeyPathEditors.size })
        assertTrue(fx.onFx { json.keyBindings.containsAll(listOf(COPY_KEY_PATH_KEYS, GO_TO_KEY_PATH_KEYS)) })
        fx.onFx { intelligence.close() }
        assertNull(keyPathsOf(json))
        assertEquals(emptyList(), fx.onFx { json.keyBindings.toList() }, "the keys are free again")
        assertEquals(overlaysBefore, fx.onFx { CaretOverlays.editorCount }, "the note's overlay is gone")
        assertEquals(before, fx.onFx { KeyPathEditors.size })
        assertEquals(0, json.subscribed, "the index no longer follows the text")
    }

    @Test
    fun `Go to Path acts in the focused editor with a key path source, else the menu says why not`() {
        val intelligence = keyPathing(PySpec())
        val json = editor("a.json", "{}")
        val plain = editor("a.txt", "x")
        fx.onFx {
            intelligence.addKeyPathSource({ it.toString().endsWith(".json") }, "JSON") { _, _, _ -> Empty }
            intelligence.extend(json)
            intelligence.extend(plain)
        }
        var opened = 0
        fx.onFx { KeyPathEditors.of(json)?.onGoTo = { (++opened > 0) } }
        var focused: ExtensibleCodeEditor? = null
        fx.onFx { intelligence.keyPathNavigations.isFocused = { it === focused } }
        assertEquals("no editor with key paths focused", fx.onFx { intelligence.goToKeyPathBlocker() })
        assertFalse(fx.onFx { intelligence.goToKeyPath() }, "no editor focused")

        focused = plain
        assertEquals("no editor with key paths focused", fx.onFx { intelligence.goToKeyPathBlocker() })
        assertFalse(fx.onFx { intelligence.goToKeyPath() }, "no key path source")
        assertEquals(0, opened)

        focused = json
        assertNull(fx.onFx { intelligence.goToKeyPathBlocker() })
        assertTrue(fx.onFx { intelligence.goToKeyPath() })
        assertEquals(1, opened)

        fx.onFx { KeyPathEditors.of(json)?.onGoTo = { false } }
        assertFalse(fx.onFx { intelligence.goToKeyPath() }, "the field did not open")
        fx.onFx { KeyPathEditors.of(json)?.onGoTo = null }
        assertFalse(fx.onFx { intelligence.goToKeyPath() }, "nothing opens it")
    }

    @Test
    fun `Go to Path of a window opens only the field of its own editor, whatever has the focus in another window`() {
        val first = keyPathing(PySpec())
        val second = anotherKeyPathing()
        val inFirst = editor("a.json", "{}")
        val inSecond = editor("b.json", "{}")
        fx.onFx {
            first.addKeyPathSource({ true }, "JSON") { _, _, _ -> Empty }
            second.addKeyPathSource({ true }, "JSON") { _, _, _ -> Empty }
            first.extend(inFirst)
            second.extend(inSecond)
        }
        val opened = mutableListOf<String>()
        fx.onFx {
            KeyPathEditors.of(inFirst)?.onGoTo = { opened.add("first").let { true } }
            KeyPathEditors.of(inSecond)?.onGoTo = { opened.add("second").let { true } }
            // A focus owner survives its window's deactivation: both editors still "have the focus".
            first.keyPathNavigations.isFocused = { true }
            second.keyPathNavigations.isFocused = { true }
        }

        assertTrue(fx.onFx { first.goToKeyPath() })
        assertTrue(fx.onFx { second.goToKeyPath() })

        assertEquals(listOf("first", "second"), opened)

        fx.onFx { first.keyPathNavigations.isFocused = { it === inSecond } }
        assertEquals("no editor with key paths focused", fx.onFx { first.goToKeyPathBlocker() })
        assertFalse(fx.onFx { first.goToKeyPath() }, "the other window's editor is not this window's")
        assertNull(fx.onFx { second.goToKeyPathBlocker() })
        fx.onFx { second.close() }
        assertEquals(
            "no editor with key paths focused",
            fx.onFx { second.goToKeyPathBlocker() },
            "a closed window has none",
        )
    }

    @Test
    fun `an editor renamed from a source's file to a served one and back keeps its one gutter column`() {
        val spec = PySpec()
        val intelligence =
            diagnosing(spec) { listOf(DiagnosticsFeature({ false }, schedule = delaysNeverRun)) }
        fx.fake.awaitRunning(spec)
        fx.onFx { intelligence.addDiagnosticsSource({ it.toString().endsWith(".json") }, "JSON", firstChar) }
        val editor = editor("a.json", "{")
        fx.onFx { intelligence.extend(editor) }
        assertEquals(1, fx.onFx { editor.gutterColumns.size })

        fx.onFx { editor.fileProperty.set(folder.resolve("a.py")) }
        assertEquals(emptyList(), shownBy(editor), "the server's diagnostics, none yet")

        fx.onFx { editor.fileProperty.set(folder.resolve("a.json")) }
        assertEquals(listOf("JSON"), shownBy(editor))
        assertEquals(1, fx.onFx { editor.gutterColumns.size })
    }

    @Test
    fun `next and previous problem act on the focused source editor, and the blocker says when none can`() {
        val intelligence = diagnosing(PySpec())
        fx.onFx { intelligence.addDiagnosticsSource({ it.toString().endsWith(".json") }, "JSON", firstChar) }
        val json = editor("a.json", "{ }")
        val plain = editor("a.txt", "x")
        fx.onFx {
            intelligence.extend(json)
            intelligence.extend(plain)
            // The source feature's hover builds controls: out of reach without a scene, so this replaces it.
            EditorDiagnostics.hover(json) { true }
        }
        json.caret = 2
        var focused: ExtensibleCodeEditor? = null
        fx.onFx { intelligence.problems.isFocused = { it === focused } }
        assertEquals("no editor with problems checked", fx.onFx { intelligence.problemBlocker() })
        assertFalse(fx.onFx { intelligence.nextProblem() }, "no editor focused")

        focused = plain
        assertEquals("no editor with problems checked", fx.onFx { intelligence.problemBlocker() })
        assertFalse(fx.onFx { intelligence.nextProblem() }, "no diagnostics owner")
        assertFalse(fx.onFx { intelligence.previousProblem() })

        focused = json
        assertNull(fx.onFx { intelligence.problemBlocker() })
        assertTrue(fx.onFx { intelligence.nextProblem() })
        assertEquals(0, json.caret, "wrapped to the one problem")
        json.caret = 0
        assertTrue(fx.onFx { intelligence.previousProblem() })
        assertEquals(0, json.caret)
        assertEquals(listOf(0, 0), json.caretMoves.takeLast(2))
    }

    @Test
    fun `the focused editor is the extended one with the focus, whatever it shows, none after its handle closes`() {
        val intelligence = diagnosing(PySpec())
        val plain = editor("a.txt", "x")
        val other = editor("b.txt", "y")
        val handle = fx.onFx { intelligence.extend(plain) }
        fx.onFx { intelligence.extend(other) }
        var focused: ExtensibleCodeEditor? = null
        fx.onFx { intelligence.problems.isFocused = { it === focused } }
        assertNull(fx.onFx { intelligence.focusedEditor() }, "no editor focused")

        focused = plain
        assertSame(plain, fx.onFx { intelligence.focusedEditor() }, "also without a diagnostics owner")
        focused = other
        assertSame(other, fx.onFx { intelligence.focusedEditor() })

        fx.onFx { handle?.close() }
        focused = plain
        assertNull(fx.onFx { intelligence.focusedEditor() }, "a closed editor is no longer asked")
    }

    @Test
    fun `F2 and Shift+F2 are bound on every extended editor until its handle closes`() {
        val intelligence = diagnosing(PySpec())
        val plain = editor("a.txt", "x")
        val handle = fx.onFx { intelligence.extend(plain) }
        assertEquals(setOf(NEXT_PROBLEM_KEYS, PREVIOUS_PROBLEM_KEYS), fx.onFx { plain.keyBindings.toSet() })
        assertFalse(fx.onFx { plain.keyActions.getValue(NEXT_PROBLEM_KEYS)() }, "no owner, key not taken")

        fx.onFx { handle?.close() }
        assertEquals(emptyList(), fx.onFx { plain.keyBindings.toList() })
        fx.onFx { intelligence.problems.isFocused = { true } }
        val owned = fx.onFx { EditorDiagnostics.own(plain) { emptyList() } }
        assertFalse(fx.onFx { intelligence.nextProblem() }, "a closed editor is no longer asked")
        assertEquals("no editor with problems checked", fx.onFx { intelligence.problemBlocker() })
        fx.onFx { owned.close() }
    }

    @Test
    fun `a source completes the editors no server serves, a served editor asks only its server`() {
        val spec = PySpec()
        val intelligence = completing(spec)
        val server = fx.fake.awaitRunning(spec) as FeatureServer
        fx.onFx { intelligence.addCompletionSource({ true }, source) }
        val py = editor("a.py", "os")
        val jsh = editor("a.jsh", "s")
        fx.onFx {
            intelligence.extend(py)
            intelligence.extend(jsh)
        }

        fx.onFx { py.typeKey(".") }
        awaitTrue("the server asked") { server.completions.size == 1 }
        fx.onFx { jsh.typeKey(".") }

        assertEquals(listOf<Pair<ExtensibleCodeEditor, Int>>(jsh to 2), sourceCalls.toList())
        assertEquals(1, server.completions.size, "the editor of the source did not ask the server")
        assertNull(fx.onFx { intelligence.bindingFor(jsh.file.value) }, "no binding, so no other feature")
    }

    @Test
    fun `an editor renamed away from the source loses its completion, gains it back, and loses it with the window`() {
        val intelligence = completing(PySpec())
        fx.onFx { intelligence.addCompletionSource({ it.toString().endsWith(".jsh") }, source) }
        val jsh = editor("a.jsh", "s")
        fx.onFx { intelligence.extend(jsh) }
        fx.onFx { jsh.typeKey(".") }
        assertEquals(1, sourceCalls.size)

        fx.onFx { jsh.fileProperty.set(folder.resolve("a.txt")) }
        assertEquals(problemKeys, fx.onFx { jsh.subscribed }, "the completion let go of the editor")
        fx.onFx { jsh.typeKey(".") }
        assertEquals(1, sourceCalls.size)

        fx.onFx { jsh.fileProperty.set(folder.resolve("b.jsh")) }
        fx.onFx { jsh.typeKey(".") }
        assertEquals(2, sourceCalls.size)

        fx.onFx { intelligence.close() }
        assertEquals(0, fx.onFx { jsh.subscribed })
    }

    @Test
    fun `a source added after the editors opened reaches the one no server serves, closing its handle takes it away`() {
        val spec = PySpec()
        val intelligence = completing(spec)
        val server = fx.fake.awaitRunning(spec) as FeatureServer
        val py = editor("a.py", "os")
        val jsh = editor("a.jsh", "s")
        fx.onFx {
            intelligence.extend(py)
            intelligence.extend(jsh)
        }
        val handle = fx.onFx { intelligence.addCompletionSource({ true }, source) }
        fx.onFx { py.typeKey(".") }
        awaitTrue("the server asked") { server.completions.size == 1 }
        fx.onFx { jsh.typeKey(".") }
        assertEquals(listOf<Pair<ExtensibleCodeEditor, Int>>(jsh to 2), sourceCalls.toList())

        fx.onFx { handle.close() }
        assertEquals(problemKeys, fx.onFx { jsh.subscribed })
        fx.onFx { jsh.typeKey(".") }
        assertEquals(1, sourceCalls.size)
    }
}
