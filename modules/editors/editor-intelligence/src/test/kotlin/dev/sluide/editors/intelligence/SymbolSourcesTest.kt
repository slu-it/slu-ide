package dev.sluide.editors.intelligence

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.PreviewTexts
import dev.sluide.editors.intelligence.binding.BindingFeature
import dev.sluide.editors.intelligence.binding.SourcePosition
import dev.sluide.editors.intelligence.completion.CompletionFeature
import dev.sluide.editors.intelligence.diagnostics.SourceDiagnosticsFeature
import dev.sluide.editors.intelligence.format.FormatFeature
import dev.sluide.editors.intelligence.keypath.KeyPathFeature
import dev.sluide.editors.intelligence.navigation.DEFINITION
import dev.sluide.editors.intelligence.navigation.FakeTargetView
import dev.sluide.editors.intelligence.navigation.NavigationFeature
import dev.sluide.editors.intelligence.navigation.REFERENCES
import dev.sluide.editors.intelligence.navigation.navigationBlocker
import dev.sluide.editors.intelligence.rename.FakeRenameView
import dev.sluide.editors.intelligence.sourcesymbols.SymbolSourceFeature
import dev.sluide.editors.intelligence.status.StatusFeature
import dev.sluide.editors.intelligence.ui.SourceHoverFeature
import javafx.collections.FXCollections
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.Collections
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The window's symbol sources (ADR 0201): the first registered that applies serves an editor no server serves, live and
 * through renames, with its keys and context menu items; the Navigate menu's Go to Definition and Find Usages and
 * their blockers fall back to the focused editor with a symbol source, Back steps from it, and closing the window
 * takes it all away. The sources answer at once on the test's FX thread.
 */
class SymbolSourcesTest {
    @TempDir
    lateinit var folder: Path

    private lateinit var fx: FxServers

    @AfterEach
    fun close() = fx.close()

    private val view = FakeTargetView()

    /** The preview texts each list of places was made with. */
    private val previews = mutableListOf<PreviewTexts>()
    private val symbols =
        SymbolSourceFeature(
            Runnable::run,
            Runnable::run,
            targets = { _, texts ->
                previews += texts
                view
            },
            renames = { FakeRenameView() },
        )

    private fun intelligence(
        features: CodeIntelligence.() -> List<BindingFeature> = { emptyList() },
    ): CodeIntelligence {
        fx = FxServers(folder, PySpec())
        return fx.onFx {
            CodeIntelligence(
                fx.servers,
                FXCollections.observableSet(),
                CompletionFeature(),
                SourceDiagnosticsFeature(),
                KeyPathFeature(),
                FormatFeature(),
                SourceHoverFeature(),
                StatusFeature(),
                symbols,
            ) { features() }
        }
    }

    /** `a: &x 1\nb: *x\n` in an editor of [name], the caret on the alias. */
    private fun editor(name: String) = FakeCodeEditor(folder.resolve(name), "a: &x 1\nb: *x\n").apply { caret = 12 }

    /** The files the sources were asked about, by source. */
    private val asked = Collections.synchronizedList(mutableListOf<Pair<String, Path>>())

    private fun source(name: String) =
        object : SymbolSource by FakeSymbolSourceDelegate {
            override fun symbolAt(
                file: Path,
                text: String,
                offset: Int,
                cancelled: () -> Boolean,
            ): SourceSymbol? {
                asked += name to file
                return FakeSymbolSourceDelegate.symbolAt(file, text, offset, cancelled)
            }
        }

    /** Go to Definition with the key in [editor]; whether the key was there. */
    private fun goToDefinition(editor: FakeCodeEditor): Boolean =
        fx.onFx { editor.keyActions[GO_TO_DEFINITION_KEYS]?.invoke() } ?: false

    @Test
    fun `a symbol source serves the editors no server serves, the first registered that applies, live`() {
        val intelligence = intelligence()
        val py = editor("a.py")
        val yml = editor("a.yml")
        val txt = editor("a.txt")
        fx.onFx { listOf(py, yml, txt).forEach { intelligence.extend(it) } }

        val first = fx.onFx { intelligence.addSymbolSource({ it.toString().endsWith(".yml") }, source("YAML")) }
        assertTrue(goToDefinition(yml))
        assertTrue(previews.single() === intelligence.previewTexts, "the list's preview reads the window's texts")
        assertFalse(goToDefinition(txt), "no source applies")
        val second = fx.onFx { intelligence.addSymbolSource({ true }, source("any")) }
        assertTrue(goToDefinition(yml))
        assertTrue(goToDefinition(txt))
        assertFalse(goToDefinition(py), "a served file has none")
        val files = listOf("YAML" to yml.file.value, "YAML" to yml.file.value, "any" to txt.file.value)
        assertEquals(files, asked.toList())

        fx.onFx { yml.fileProperty.set(folder.resolve("b.yml")) }
        assertTrue(goToDefinition(yml))
        assertEquals("YAML" to folder.resolve("b.yml"), asked.last(), "the renamed file, the same source")

        fx.onFx { first.close() }
        goToDefinition(yml)
        assertEquals("any", asked.last().first)
        fx.onFx { second.close() }
        assertFalse(goToDefinition(yml))
        assertFalse(goToDefinition(txt))
    }

    @Test
    fun `the context menu shows the symbol items first and acts at the right-click's place`() {
        val intelligence = intelligence()
        val yml = editor("a.yml").apply { caret = 0 }
        fx.onFx {
            intelligence.addSymbolSource({ true }, source("YAML"))
            intelligence.addFormatSource({ true }, NoFormats)
            intelligence.extend(yml)
        }
        val items = fx.onFx { yml.menuItems(EditorMenuTarget(1, 4)) }
        assertEquals(listOf("Go to Definition", "Find Usages", "Rename…"), items.take(3).map { it.text })
        assertTrue(items.size > 3, "the format source's items follow")

        fx.onFx { items.first().fire() }
        assertEquals(listOf(4), yml.caretMoves, "the definition of the alias at line 2, column 5")
    }

    @Test
    fun `Go to Definition and Find Usages of the Navigate menu act on the focused source editor, Back steps from it`() {
        val intelligence = intelligence()
        val yml = editor("a.yml")
        val txt = editor("a.txt")
        fx.onFx {
            intelligence.addSymbolSource({ it.toString().endsWith(".yml") }, source("YAML"))
            intelligence.extend(yml)
            intelligence.extend(txt)
        }
        var focused: ExtensibleCodeEditor? = null
        fx.onFx { symbols.navigations.isFocused = { it === focused } }
        assertEquals("no code editor focused", fx.onFx { intelligence.definitionBlocker() })
        assertEquals("no code editor focused", fx.onFx { intelligence.usagesBlocker() })
        assertFalse(fx.onFx { intelligence.goToDefinition() })
        assertFalse(fx.onFx { intelligence.findUsages() })

        focused = txt
        assertEquals("no code editor focused", fx.onFx { intelligence.definitionBlocker() }, "no source applies")

        focused = yml
        assertNull(fx.onFx { intelligence.definitionBlocker() })
        assertNull(fx.onFx { intelligence.usagesBlocker() })
        assertEquals("no code editor focused", fx.onFx { intelligence.fileStructureBlocker() }, "the server's only")
        yml.caret = 4
        assertTrue(fx.onFx { intelligence.findUsages() })
        assertEquals(listOf(12), yml.caretMoves, "the anchor's one usage, jumped to")
        assertTrue(fx.onFx { intelligence.goToDefinition() })
        assertEquals(listOf(12, 4), yml.caretMoves, "the alias's definition")
        val file = yml.file.value
        assertEquals(
            listOf(SourcePosition(file, 0, 4), SourcePosition(file, 1, 4)),
            fx.onFx { intelligence.history.places.first },
        )

        // The history skips places in files that do not exist.
        file.writeText(yml.text)
        assertTrue(fx.onFx { intelligence.back() })
        assertEquals(12, yml.caret, "back in the editor")
    }

    @Test
    fun `a focused bound editor keeps the Navigate menu's definition and usages, its server's blocker included`() {
        val bound = FakeTargetView()
        val intelligence =
            intelligence { listOf(NavigationFeature(navigation, view = { bound })) }
        val py = editor("a.py")
        fx.onFx {
            intelligence.addSymbolSource({ true }, source("any"))
            intelligence.extend(py)
            intelligence.navigation.isFocused = { true }
            symbols.navigations.isFocused = { true }
        }
        val binding = checkNotNull(fx.onFx { intelligence.focusedBinding })
        // In one task on the FX thread: the server's state, which the blockers read, cannot change meanwhile.
        val (definition, placeholder) =
            fx.onFx {
                val blocker = navigationBlocker(binding, DEFINITION)
                assertEquals(blocker, intelligence.definitionBlocker())
                assertTrue(intelligence.goToDefinition())
                blocker to bound.placeholder
            }
        assertEquals(definition?.let { "Go to Definition is not available ($it)" }, placeholder)
        val (usages, usagesPlaceholder) =
            fx.onFx {
                val blocker = navigationBlocker(binding, REFERENCES)
                assertEquals(blocker, intelligence.usagesBlocker())
                assertTrue(intelligence.findUsages())
                blocker to bound.placeholder
            }
        assertEquals(usages?.let { "Find Usages is not available ($it)" } ?: "Finding usages…", usagesPlaceholder)
        assertEquals(emptyList(), asked.toList(), "the server's editor never asks a source")
    }

    @Test
    fun `the preview under the list reads the unsaved text of an editor with a symbol source, not the disk`() {
        val intelligence = intelligence()
        // Its file is not on disk: only the editor has the text.
        val yml = editor("a.yml")
        val py = editor("a.py")
        fx.onFx {
            intelligence.addSymbolSource({ true }, source("YAML"))
            intelligence.extend(yml)
            intelligence.extend(py)
            yml.edit(0, 0, "# unsaved\n")
        }
        // The preview's loads answer through Platform.runLater, which needs the FX toolkit: its editors are asked.
        val text =
            fx.onFx {
                intelligence
                    .unsavedTexts()
                    .firstOrNull { it.file == yml.file.value }
                    ?.text
                    ?.invoke()
            }

        assertEquals("# unsaved\na: &x 1\nb: *x\n", text)
        val bound =
            fx.onFx {
                intelligence
                    .unsavedTexts()
                    .firstOrNull { it.file == py.file.value }
                    ?.text
                    ?.invoke()
            }
        assertEquals(py.text, bound, "a bound editor's text too")
    }

    @Test
    fun `closing the window takes the symbols away`() {
        val intelligence = intelligence()
        val yml = editor("a.yml")
        fx.onFx {
            intelligence.addSymbolSource({ true }, source("YAML"))
            intelligence.extend(yml)
        }
        assertTrue(GO_TO_DEFINITION_KEYS in yml.keyBindings)

        fx.onFx { intelligence.close() }
        assertEquals(emptyList(), yml.featureKeyBindings)
        assertEquals(emptyList(), fx.onFx { symbols.navigations.editors.toList() })
    }

    /** A format source that offers nothing, so that its items show. */
    private object NoFormats : FormatSource {
        override val actions = listOf(FormatAction.REFORMAT)

        override fun format(
            file: Path,
            action: FormatAction,
            request: FormatRequest,
            cancelled: () -> Boolean,
        ): FormatResult? = null
    }
}

/** The anchor `x` at 4 and its alias at 12 of `a: &x 1\nb: *x\n`; renames nothing. */
private object FakeSymbolSourceDelegate : SymbolSource {
    private val anchor = SourceRange(4, 5)
    private val alias = SourceRange(12, 13)

    override fun symbolAt(
        file: Path,
        text: String,
        offset: Int,
        cancelled: () -> Boolean,
    ): SourceSymbol? =
        when (offset) {
            in 4..5 -> SourceSymbol("x", anchor, anchor, listOf(alias), true)
            in 12..13 -> SourceSymbol("x", alias, anchor, listOf(alias), true)
            else -> null
        }

    override fun nameError(name: String): String? = null

    override fun rename(
        file: Path,
        text: String,
        symbol: SourceSymbol,
        newName: String,
    ): SourceRenameResult = SourceRenameResult.Refused("no")
}
