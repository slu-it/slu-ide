package dev.sluide.editors.intelligence.format

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.CodeIntelligence
import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.FormatAction
import dev.sluide.editors.intelligence.FormatRequest
import dev.sluide.editors.intelligence.FormatResult
import dev.sluide.editors.intelligence.FormatSource
import dev.sluide.editors.intelligence.FxServers
import dev.sluide.editors.intelligence.PySpec
import dev.sluide.editors.intelligence.REFORMAT_KEYS
import dev.sluide.editors.intelligence.completion.CompletionFeature
import dev.sluide.editors.intelligence.diagnostics.SourceDiagnosticsFeature
import dev.sluide.editors.intelligence.keypath.KeyPathFeature
import dev.sluide.editors.intelligence.ui.CaretOverlays
import javafx.collections.FXCollections
import javafx.scene.control.IndexRange
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.Collections
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The window's format sources: the first registered that applies serves an editor no server serves, live, with its
 * menu items and Shortcut+Alt+L until it is detached; the Code menu's `format`, `formatBlocker` and `formatLabel` act
 * on the focused editor. The sources answer at once on the test's FX thread.
 */
class FormatFeatureTest {
    @TempDir
    lateinit var folder: Path

    private lateinit var fx: FxServers

    @AfterEach
    fun close() = fx.close()

    /** The actions the sources were asked to run, with the file. */
    private val asked = Collections.synchronizedList(mutableListOf<Pair<Path, FormatAction>>())

    /** Whether the sources' last run was cancelled when it answered. */
    @Volatile
    private var cancelledWhenAnswering: Boolean? = null

    /** A source offering [offered] that answers nothing, as a cancelled one does: a note needs the FX toolkit. */
    private fun source(vararg offered: FormatAction) =
        object : FormatSource {
            override val actions = offered.toList()

            override fun format(
                file: Path,
                action: FormatAction,
                request: FormatRequest,
                cancelled: () -> Boolean,
            ): FormatResult? {
                asked += file to action
                cancelledWhenAnswering = cancelled()
                return null
            }
        }

    private fun intelligence(formats: FormatFeature = FormatFeature(Runnable::run, Runnable::run)): CodeIntelligence {
        fx = FxServers(folder, PySpec())
        return fx.onFx {
            CodeIntelligence(
                fx.servers,
                FXCollections.observableSet(),
                CompletionFeature(),
                SourceDiagnosticsFeature(),
                KeyPathFeature(),
                formats,
            ) { emptyList() }
        }
    }

    private fun editor(
        name: String,
        text: String = "{}",
    ) = FakeCodeEditor(folder.resolve(name), text)

    private fun menu(editor: FakeCodeEditor): List<String> = fx.onFx { editor.menuItems().map { it.text } }

    @Test
    fun `a format source serves the editors no server serves, the first registered that applies, live`() {
        val intelligence = intelligence()
        val py = editor("a.py", "x")
        val json = editor("a.json")
        val txt = editor("a.txt")
        fx.onFx { listOf(py, json, txt).forEach { intelligence.extend(it) } }

        val first =
            fx.onFx { intelligence.addFormatSource({ it.toString().endsWith(".json") }, source(FormatAction.MINIFY)) }
        assertEquals(listOf("Minify File"), menu(json))
        assertEquals(emptyList(), menu(txt))

        val second = fx.onFx { intelligence.addFormatSource({ true }, source(FormatAction.SORT_KEYS)) }
        assertEquals(listOf("Minify File"), menu(json), "the first registered wins")
        assertEquals(listOf("Sort Keys"), menu(txt))
        assertEquals(emptyList(), menu(py), "a served file has none")
        assertEquals(
            false,
            fx.onFx { txt.keyActions[REFORMAT_KEYS]?.invoke() },
            "a source without Reformat leaves the key",
        )

        fx.onFx { json.fileProperty.set(folder.resolve("b.json")) }
        assertEquals(listOf("Minify File"), menu(json), "a rename the source stays for keeps it")
        fx.onFx { json.menuItems().single().fire() }
        assertEquals(listOf(folder.resolve("b.json") to FormatAction.MINIFY), asked.toList(), "for the new name")

        fx.onFx { first.close() }
        assertEquals(listOf("Sort Keys"), menu(json))

        fx.onFx { second.close() }
        assertEquals(emptyList(), menu(json))
        assertEquals(emptyList(), menu(txt))
    }

    @Test
    fun `Shortcut+Alt+L runs Reformat, closing the window takes the key, items, note and editor away`() {
        val intelligence = intelligence()
        val overlaysBefore = fx.onFx { CaretOverlays.editorCount }
        val json = editor("a.json")
        fx.onFx {
            intelligence.addFormatSource({ true }, source(FormatAction.REFORMAT))
            intelligence.extend(json)
        }

        assertEquals(true, fx.onFx { json.keyActions[REFORMAT_KEYS]?.invoke() })

        assertEquals(listOf(folder.resolve("a.json") to FormatAction.REFORMAT), asked.toList())
        assertEquals(overlaysBefore + 1, fx.onFx { CaretOverlays.editorCount }, "the note is a caret overlay")
        fx.onFx { intelligence.close() }
        assertEquals(emptyList(), fx.onFx { json.keyBindings.toList() }, "the key is free again")
        assertEquals(emptyList(), menu(json))
        assertEquals(overlaysBefore, fx.onFx { CaretOverlays.editorCount }, "the note's overlay is gone")
        assertEquals(0, json.subscribed, "nothing follows the text any more")
        fx.onFx { intelligence.formatNavigations.isFocused = { true } }
        assertFalse(fx.onFx { intelligence.format(FormatAction.REFORMAT) }, "the Code menu no longer finds it")
    }

    @Test
    fun `the Code menu acts on the focused editor whose source offers the action, else says why not`() {
        val intelligence = intelligence()
        val json = editor("a.json")
        val plain = editor("a.txt")
        fx.onFx {
            intelligence.addFormatSource({ it.toString().endsWith(".json") }, source(FormatAction.REFORMAT))
            intelligence.extend(json)
            intelligence.extend(plain)
        }
        var focused: ExtensibleCodeEditor? = null
        fx.onFx { intelligence.formatNavigations.isFocused = { it === focused } }
        val none = "No editor that can reformat has the focus"
        assertEquals(none, fx.onFx { intelligence.formatBlocker(FormatAction.REFORMAT) })
        assertFalse(fx.onFx { intelligence.format(FormatAction.REFORMAT) }, "no editor focused")
        assertEquals("Reformat File", fx.onFx { intelligence.formatLabel(FormatAction.REFORMAT) })

        focused = plain
        assertEquals(none, fx.onFx { intelligence.formatBlocker(FormatAction.REFORMAT) })
        assertFalse(fx.onFx { intelligence.format(FormatAction.REFORMAT) }, "no format source")

        focused = json
        assertEquals(
            "No editor that can sort keys has the focus",
            fx.onFx { intelligence.formatBlocker(FormatAction.SORT_KEYS) },
            "its source does not offer it",
        )
        assertFalse(fx.onFx { intelligence.format(FormatAction.SORT_KEYS) })
        assertEquals(emptyList(), asked.toList())
        assertNull(fx.onFx { intelligence.formatBlocker(FormatAction.REFORMAT) })
        assertTrue(fx.onFx { intelligence.format(FormatAction.REFORMAT) })
        assertEquals(listOf(folder.resolve("a.json") to FormatAction.REFORMAT), asked.toList())

        json.selected = IndexRange(0, 1)
        assertEquals("Reformat Selection", fx.onFx { intelligence.formatLabel(FormatAction.REFORMAT) })
        assertEquals("Minify File", fx.onFx { intelligence.formatLabel(FormatAction.MINIFY) }, "not offered")
        json.editable = false
        assertEquals("The file is read-only", fx.onFx { intelligence.formatBlocker(FormatAction.REFORMAT) })
    }

    @Test
    fun `a rename the source stays for cancels the run out`() {
        val tasks = Collections.synchronizedList(mutableListOf<Runnable>())
        // The results are never brought back: a note needs the FX toolkit.
        val intelligence = intelligence(FormatFeature(tasks::add) {})
        val json = editor("a.json")
        fx.onFx {
            intelligence.addFormatSource({ true }, source(FormatAction.REFORMAT))
            intelligence.extend(json)
            json.keyActions[REFORMAT_KEYS]?.invoke()
            json.fileProperty.set(folder.resolve("b.json"))
        }

        tasks.single().run()

        assertEquals(true, cancelledWhenAnswering)
    }
}
