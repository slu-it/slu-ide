package dev.sluide.editors.intelligence.sourcesymbols

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.intelligence.CodeIntelligence
import dev.sluide.editors.intelligence.EditorUiFixture
import dev.sluide.editors.intelligence.InstallPrompts
import dev.sluide.editors.intelligence.PySpec
import dev.sluide.editors.intelligence.SourceRange
import dev.sluide.editors.intelligence.SourceRenameResult
import dev.sluide.editors.intelligence.SourceSymbol
import dev.sluide.editors.intelligence.SymbolSource
import dev.sluide.editors.intelligence.addSymbolSource
import dev.sluide.editors.intelligence.awaitTrue
import dev.sluide.editors.intelligence.syncingServer
import dev.sluide.languageservers.FakeLanguageServers
import dev.sluide.projectdata.ProjectDataStore
import javafx.application.Platform
import javafx.event.Event
import javafx.event.EventType
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.VBox
import javafx.scene.text.Text
import javafx.stage.Popup
import javafx.stage.Stage
import javafx.stage.Window
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A symbol source in a real code view no server serves, wired by the window's code intelligence on the real threads:
 * Shortcut+B jumps and Back returns, Alt+F7 lists the usages with the unsaved text in the preview and Enter jumps,
 * Shift+F6 renames in one undo step, the caret resting on a name paints its occurrences, and Shortcut+hover links the
 * name that Shortcut+click jumps from. The decisions are `SourceNavigationTest`'s, `SourceRenameTest`'s and
 * `SymbolLinksTest`'s. Needs a display: key and mouse routing past RichTextFX, the popups, the field's focus, the undo
 * manager and the overlays' styled text exist only in a shown scene.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class SourceSymbolsUiTest : EditorUiFixture() {
    @TempDir
    lateinit var dir: Path

    private lateinit var servers: FakeLanguageServers
    private lateinit var intelligence: CodeIntelligence

    /** The anchor `x` at 4, its aliases at 12 and 18. */
    private val text = "a: &x 1\nb: *x\nc: *x\n"
    private val file get() = dir.resolve("a.yml")

    @Start
    fun start(stage: Stage) = startStage(stage)

    @AfterEach
    fun close() {
        closeView()
        fx { intelligence.close() }
        servers.close()
    }

    private fun setUp(
        robot: FxRobot,
        text: String = this.text,
    ): ExtensibleCodeEditor {
        val spec = PySpec()
        servers = FakeLanguageServers(listOf(spec), dir, dispatch = Platform::runLater) { syncingServer() }
        val prompts = InstallPrompts(ProjectDataStore(dir.resolve("p"), dir.resolve("shared.json"), emptyList()))
        intelligence = fx { CodeIntelligence(servers.servers, prompts) { false } }
        AnchorSource.asked.clear()
        fx { intelligence.addSymbolSource({ it.toString().endsWith(".yml") }, AnchorSource) }
        val editor = open(robot, file, text, listOf(intelligence))
        // The Navigate menu and Back act on the focused editor.
        robot.interact { area().requestFocus() }
        return editor
    }

    /** A key [type] event fired at the text area, as the window dispatches it: a popup shown gets it first. */
    private fun key(
        robot: FxRobot,
        type: EventType<KeyEvent>,
        code: KeyCode,
        character: String = "",
        shift: Boolean = false,
        shortcut: Boolean = false,
        alt: Boolean = false,
    ) {
        val mac = "mac" in System.getProperty("os.name").lowercase()
        val area = area()
        robot.interact {
            Event.fireEvent(area, KeyEvent(type, character, "", code, shift, shortcut && !mac, alt, shortcut && mac))
        }
    }

    @Test
    fun `Shortcut+B on an alias jumps to its anchor, and Back returns to the alias`(robot: FxRobot) {
        val editor = setUp(robot)
        robot.interact { editor.moveCaret(12) }
        key(robot, KeyEvent.KEY_PRESSED, KeyCode.B, shortcut = true)
        awaitTrue("jumped") { fx { editor.caretOffset } == 4 }

        robot.interact { intelligence.back() }
        assertEquals(12, fx { editor.caretOffset })
    }

    /** The labels of the caret popup's rows. */
    private fun rows(): List<String> =
        fx {
            popups("caret-popup")
                .singleOrNull()
                ?.content
                ?.single()
                ?.lookupAll(".caret-popup-label")
                ?.map { (it as Label).text }
                .orEmpty()
        }

    /** The text of the preview under the list. */
    private fun previewText(): String =
        fx {
            val footer = (popups("caret-popup").single().content.single() as VBox).children.last()
            footer.lookupAll(".text").filterIsInstance<Text>().joinToString("") { it.text }
        }

    @Test
    fun `Alt+F7 on the anchor lists its two usages over the unsaved text, and Enter on the second jumps there`(
        robot: FxRobot,
    ) {
        val editor = setUp(robot)
        robot.interact {
            editor.moveCaret(text.length)
            editor.applyEdits(listOf(OffsetEdit(text.length, text.length, "# unsaved")))
            editor.moveCaret(4)
        }
        key(robot, KeyEvent.KEY_PRESSED, KeyCode.F7, alt = true)
        awaitTrue("the list") { rows().size == 2 }
        assertEquals(listOf("a.yml:2", "a.yml:3"), rows())
        awaitTrue("the editor's text in the preview") { previewText().contains("# unsaved") }

        key(robot, KeyEvent.KEY_PRESSED, KeyCode.DOWN)
        key(robot, KeyEvent.KEY_PRESSED, KeyCode.ENTER)
        assertEquals(18, fx { editor.caretOffset })
        assertEquals(emptyList(), popups("caret-popup"))
    }

    /** The rename field while it shows. */
    private fun field(): TextField? =
        fx {
            Window
                .getWindows()
                .filterIsInstance<Popup>()
                .filter { it.isShowing }
                .firstNotNullOfOrNull { it.scene.lookup(".rename-field") as? TextField }
        }

    @Test
    fun `Shift+F6, a new name and Enter rename the anchor and its aliases in one undo step`(robot: FxRobot) {
        val editor = setUp(robot)
        robot.interact { editor.moveCaret(13) }
        key(robot, KeyEvent.KEY_PRESSED, KeyCode.F6, shift = true)
        awaitTrue("the rename field") { field() != null }
        val field = checkNotNull(field())
        assertEquals("x", fx { field.text })

        robot.interact { field.replaceSelection("") }
        for (character in "base") key(robot, KeyEvent.KEY_TYPED, KeyCode.UNDEFINED, character.toString())
        key(robot, KeyEvent.KEY_PRESSED, KeyCode.ENTER)
        awaitTrue("renamed") { fx { editor.text } == "a: &base 1\nb: *base\nc: *base\n" }
        assertEquals(16, fx { editor.caretOffset }, "one character into the new name, as it was in the old")

        key(robot, KeyEvent.KEY_PRESSED, KeyCode.Z, shortcut = true)
        assertEquals(text, fx { editor.text }, "one undo step takes back every place")
    }

    @Test
    fun `the caret leaving a name before the delay ends asks nothing for it`(robot: FxRobot) {
        // The alias `*x` at 12, the alias `*y` at 26.
        val editor = setUp(robot, "a: &x 1\nb: *x\nc: &y 2\nd: *y\n")
        robot.interact {
            editor.moveCaret(12)
            editor.moveCaret(26)
        }
        awaitTrue("the y places painted") { fx { area().lookupAll(".ci-occurrence-write").isNotEmpty() } }
        // A question for `x` would have been asked before `y`'s, whose answer painted.
        assertEquals(listOf(26), AnchorSource.asked.toList(), "the delay of `x` was cancelled")
    }

    @Test
    fun `the Navigate menu's Go to Definition acts on the source editor only while its text has the focus`(
        robot: FxRobot,
    ) {
        setUp(robot)
        assertEquals(null, fx { intelligence.definitionBlocker() })

        val elsewhere = Button("elsewhere")
        robot.interact {
            container.children.add(elsewhere)
            elsewhere.requestFocus()
        }
        assertEquals("no code editor focused", fx { intelligence.definitionBlocker() })
    }

    @Test
    fun `the caret resting on an alias paints the anchor and the aliases as occurrences`(robot: FxRobot) {
        val editor = setUp(robot)
        robot.interact { editor.moveCaret(12) }
        awaitTrue("painted") { fx { area().lookupAll(".ci-occurrence-read").size } >= 2 }
        assertTrue(fx { area().lookupAll(".ci-occurrence-write").isNotEmpty() })
    }

    /**
     * Fires a mouse event of [type] at the middle of the character at [offset], with Shortcut held; `false` if the
     * character has no bounds yet (before the first layout), when nothing was fired.
     */
    private fun shortcutMouse(
        robot: FxRobot,
        editor: ExtensibleCodeEditor,
        type: EventType<MouseEvent>,
        offset: Int,
    ): Boolean {
        val area = area()
        val character = fx { editor.screenBounds(offset, offset + 1) } ?: return false
        val mac = "mac" in System.getProperty("os.name").lowercase()
        val button = if (type == MouseEvent.MOUSE_MOVED) MouseButton.NONE else MouseButton.PRIMARY
        robot.interact {
            // This constructor takes scene coordinates: the event's x and y are recomputed from them for the area.
            val scene = area.localToScene(area.screenToLocal(character.centerX, character.centerY))
            Event.fireEvent(
                area,
                MouseEvent(
                    type,
                    scene.x,
                    scene.y,
                    character.centerX,
                    character.centerY,
                    button,
                    1,
                    false,
                    !mac,
                    false,
                    mac,
                    button == MouseButton.PRIMARY,
                    false,
                    false,
                    true,
                    false,
                    false,
                    null,
                ),
            )
        }
        return true
    }

    @Test
    fun `Shortcut over an alias links it once the source answered, and Shortcut+click on it jumps to the anchor`(
        robot: FxRobot,
    ) {
        val editor = setUp(robot)
        awaitTrue("the mouse moved onto the alias") { shortcutMouse(robot, editor, MouseEvent.MOUSE_MOVED, 12) }
        // Without moving again: the source's answer shows the link by itself.
        awaitTrue("the alias is styled as a link") { fx { area().lookupAll(".ci-link").isNotEmpty() } }

        shortcutMouse(robot, editor, MouseEvent.MOUSE_PRESSED, 12)
        shortcutMouse(robot, editor, MouseEvent.MOUSE_RELEASED, 12)
        awaitTrue("jumped") { fx { editor.caretOffset } == 4 }
    }

    @Test
    fun `Shortcut+click on a word before the source answered jumps, one on a colon stays a plain click`(
        robot: FxRobot,
    ) {
        val editor = setUp(robot)
        awaitTrue("laid out") { fx { editor.screenBounds(9, 10) } != null }
        shortcutMouse(robot, editor, MouseEvent.MOUSE_PRESSED, 9)
        shortcutMouse(robot, editor, MouseEvent.MOUSE_RELEASED, 9)
        val clicked = fx { editor.caretOffset }
        assertTrue(clicked in 9..10, "the press on `:` reached the editor, which put the caret at it, not $clicked")

        // No mouse move before: the source has not been asked about the second alias (at 18) yet. A plain click there
        // would leave the caret at 18 or 19.
        shortcutMouse(robot, editor, MouseEvent.MOUSE_PRESSED, 18)
        shortcutMouse(robot, editor, MouseEvent.MOUSE_RELEASED, 18)
        awaitTrue("the caret moved") { fx { editor.caretOffset } != clicked }
        assertEquals(4, fx { editor.caretOffset }, "jumped to the anchor")
    }

    @Test
    fun `Shortcut+click on a character of a linked name that is no word character jumps as the link promises`(
        robot: FxRobot,
    ) {
        // The alias `my-x` at 15, its `-` at 17; the anchor's name at 4.
        val editor = setUp(robot, "a: &my-x 1\nb: *my-x\n")
        awaitTrue("the mouse moved onto the -") { shortcutMouse(robot, editor, MouseEvent.MOUSE_MOVED, 17) }
        awaitTrue("the alias is styled as a link") { fx { area().lookupAll(".ci-link").isNotEmpty() } }

        shortcutMouse(robot, editor, MouseEvent.MOUSE_PRESSED, 17)
        shortcutMouse(robot, editor, MouseEvent.MOUSE_RELEASED, 17)
        awaitTrue("the caret moved") { fx { editor.caretOffset } != 0 }
        assertEquals(4, fx { editor.caretOffset }, "jumped to the anchor instead of a plain click's caret")
    }
}

/**
 * A symbol source over YAML-like anchors: `&name` defines, `*name` uses, names of word characters and `-`; it renames
 * every place of the name and refuses names with a space.
 */
private object AnchorSource : SymbolSource {
    /** The offsets the source was asked at, in order. */
    val asked = CopyOnWriteArrayList<Int>()

    private val place = Regex("([&*])([\\w-]+)")

    override fun symbolAt(
        file: Path,
        text: String,
        offset: Int,
        cancelled: () -> Boolean,
    ): SourceSymbol? {
        asked += offset
        val places = place.findAll(text).toList()
        val at = places.firstOrNull { range(it).let { name -> offset in name.start..name.end } } ?: return null
        val name = at.groupValues[2]
        val named = places.filter { it.groupValues[2] == name }
        val definition = named.firstOrNull { it.groupValues[1] == "&" }?.let(::range)
        val usages = named.filter { it.groupValues[1] == "*" }.map(::range)
        return SourceSymbol(name, range(at), definition, usages, true)
    }

    /** The range of [match]'s name, without its sigil. */
    private fun range(match: MatchResult): SourceRange {
        val start = match.range.first + 1
        return SourceRange(start, start + match.groupValues[2].length)
    }

    override fun nameError(name: String): String? = if (' ' in name) "No spaces" else null

    override fun rename(
        file: Path,
        text: String,
        symbol: SourceSymbol,
        newName: String,
    ): SourceRenameResult {
        val places = listOfNotNull(symbol.definition) + symbol.usages
        return SourceRenameResult.Edits(places.map { OffsetEdit(it.start, it.end, newName) })
    }
}
