package dev.sluide.translation.ui

import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.ViewActivity
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.editors.core.drawnText
import dev.sluide.editors.core.groupNodes
import dev.sluide.localmodels.InstallState
import dev.sluide.projectdata.ProjectDataStore
import dev.sluide.translation.TranslationPreferences
import dev.sluide.translation.engine.PairModel
import dev.sluide.translation.engine.Quality
import dev.sluide.translation.session.FakeDetector
import dev.sluide.translation.session.FakeEngine
import dev.sluide.translation.session.FakeInstalls
import dev.sluide.translation.session.ManualScheduler
import dev.sluide.translation.session.SourceChoice
import dev.sluide.translation.session.TranslateModel
import dev.sluide.translation.session.TranslateStatus
import dev.sluide.translation.session.english
import dev.sluide.translation.session.german
import dev.sluide.translation.session.swedish
import dev.sluide.translation.text.Markup
import javafx.beans.property.SimpleStringProperty
import javafx.event.Event
import javafx.geometry.Insets
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.control.MenuButton
import javafx.scene.control.ProgressBar
import javafx.scene.control.RadioMenuItem
import javafx.scene.control.TextField
import javafx.scene.input.Clipboard
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.BorderPane
import javafx.scene.text.Font
import javafx.scene.text.Text
import javafx.stage.Stage
import org.fxmisc.richtext.GenericStyledArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.util.concurrent.Callable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The wiring of the Translate view to its model: typing, the pickers, quality, Markdown, the notice, Copy and Open as
 * Scratch, and the read-only translation. The model runs in place with fake engine, detector and installs; its rules
 * are in `TranslateModelTest`. Needs a display.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class TranslateViewUiTest {
    @TempDir
    lateinit var dir: Path

    private val engine = FakeEngine()
    private val installs = FakeInstalls()
    private val scheduler = ManualScheduler()
    private val scratches = mutableListOf<Pair<String, String>>()
    private lateinit var model: TranslateModel
    private lateinit var view: TranslateView

    @Start
    fun start(stage: Stage) {
        val store = ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList())
        val preferences = TranslationPreferences(store, java.time.Duration.ZERO) { it.run() }
        model =
            TranslateModel(engine, FakeDetector(german), installs, preferences, Runnable::run, scheduler, { it.run() })
        view = TranslateView(model, SimpleStringProperty("")) { text, extension -> scratches += text to extension }
        stage.scene = Scene(view.node as BorderPane, 900.0, 400.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get()

    private fun <T : javafx.scene.Node> node(
        id: String,
        type: Class<T>,
    ): T = fx { type.cast(checkNotNull(FxRobot().lookup("#$id").query<javafx.scene.Node>()) { "no #$id" }) }

    @Suppress("UNCHECKED_CAST")
    private fun areas(): List<GenericStyledArea<Any?, Any?, Collection<String>>> =
        fx {
            view.node.lookupAll(".styled-text-area").map { it as GenericStyledArea<Any?, Any?, Collection<String>> }
        }

    private val left get() = areas()[0]
    private val right get() = areas()[1]

    @Test
    fun `typing reaches the model, which translates after its delay, and the tab shows it runs`(robot: FxRobot) {
        robot.interact { model.chooseTarget(english) }

        robot.interact { left.replaceText("Hallo Welt.") }
        assertEquals("Hallo Welt.", fx { model.text })
        assertEquals(ViewActivity.RUNNING, fx { view.activity.value })
        robot.interact { scheduler.fire() }

        assertEquals("HALLO WELT.", fx { right.text })
        assertEquals("Translated", fx { node("translate-status", Label::class.java).text })
        assertEquals(ViewActivity.NONE, fx { view.activity.value })
    }

    @Test
    fun `the target picker filters by what is typed and picks with Enter`(robot: FxRobot) {
        robot.interact { node("translate-target", Button::class.java).fire() }
        val search = node("translate-target-search", TextField::class.java)

        robot.interact { search.text = "swe" }
        assertEquals(
            listOf("Swedish"),
            fx {
                node(
                    "translate-target-list",
                    javafx.scene.control.ListView::class.java,
                ).items.map { (it as Choice<*>).label }
            },
        )
        robot.interact {
            Event.fireEvent(search, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false))
        }

        assertEquals(swedish, fx { model.target })
        assertEquals("Swedish", fx { node("translate-target", Button::class.java).text })
    }

    @Test
    fun `the source picker offers Detect first and picks a language`(robot: FxRobot) {
        robot.interact { model.chooseTarget(english) }
        robot.interact { node("translate-source", Button::class.java).fire() }
        val list = node("translate-source-list", javafx.scene.control.ListView::class.java)
        assertEquals("Detect", fx { (list.items.first() as Choice<*>).label })

        val search = node("translate-source-search", TextField::class.java)
        robot.interact { search.text = "GERM" }
        robot.interact {
            Event.fireEvent(search, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false))
        }

        assertEquals(SourceChoice.Picked(german), fx { model.source })
    }

    @Test
    fun `quality and markup go to the model, the menu button reads the markup`(robot: FxRobot) {
        robot.interact {
            @Suppress("UNCHECKED_CAST")
            (node("translate-quality", ComboBox::class.java) as ComboBox<Quality>).value =
                Quality.HIGH
        }
        robot.interact { markupItem("AsciiDoc").fire() }

        assertEquals(Quality.HIGH, fx { model.quality })
        assertEquals(Markup.ASCIIDOC, fx { model.markup })
        assertEquals("Markup: AsciiDoc", fx { node("translate-markup", MenuButton::class.java).text })
        assertTrue(fx { markupItem("AsciiDoc").isSelected })
        assertFalse(fx { markupItem("Plain text").isSelected })
    }

    @Test
    fun `the markup menu button explains itself and keeps one width for every markup`(robot: FxRobot) {
        val button = node("translate-markup", MenuButton::class.java)
        val widths = HashSet<Double>()
        var widest = 0.0

        for (choice in Markup.entries) {
            robot.interact { model.chooseMarkup(choice) }
            fx {
                widths += button.prefWidth(-1.0)
                assertEquals(markupLabel(choice), button.drawnText(), "the drawn text, not cut with an ellipsis")
                widest =
                    maxOf(
                        widest,
                        javafx.scene.text
                            .Text(markupLabel(choice))
                            .apply { font = button.font }
                            .layoutBounds.width,
                    )
            }
        }

        assertEquals("Keep the markup of Markdown or AsciiDoc, translate only the text", fx { button.tooltip?.text })
        assertEquals(1, widths.size, "the widths $widths")
        assertTrue(widths.single() >= widest, "the width ${widths.single()} holds the widest label $widest")
        assertEquals(widths.single(), fx { button.minWidth })
        assertEquals(widths.single(), fx { button.maxWidth })
    }

    @Test
    fun `the translation follows the output, its caret survives a status-only change, and it is read-only`(
        robot: FxRobot,
    ) {
        robot.interact { model.chooseTarget(english) }
        robot.interact { model.open("Hallo Welt.", markup = Markup.PLAIN) }
        assertEquals("Hallo Welt.", fx { left.text })
        assertEquals("HALLO WELT.", fx { right.text })

        robot.interact { right.selectRange(2, 5) }
        robot.interact { model.onChange() }
        assertEquals("LLO", fx { right.selectedText })
        assertFalse(fx { right.isEditable })

        robot.interact { model.open("Guten Tag.", markup = Markup.PLAIN) }
        assertEquals("GUTEN TAG.", fx { right.text })
    }

    @Test
    fun `the notice offers Download, then shows progress and Cancel`(robot: FxRobot) {
        val missing = PairModel("de", "en", Quality.MEDIUM)
        engine.notInstalled += missing
        robot.interact { model.chooseTarget(english) }
        robot.interact { model.open("Hallo Welt.", markup = Markup.PLAIN) }
        assertEquals("Download (0 MB)", fx { node("translate-download", Button::class.java).text })

        robot.interact { node("translate-download", Button::class.java).fire() }
        assertEquals(listOf(missing), installs.downloads.single())

        robot.interact { installs.set(missing, InstallState.Downloading(0.5)) }
        assertEquals(0.5, fx { node("translate-download-progress", ProgressBar::class.java).progress })
        robot.interact { node("translate-download-cancel", Button::class.java).fire() }
        assertEquals(listOf(missing), installs.cancels.single())
    }

    @Test
    fun `Copy and Open as Scratch take the whole translation`(robot: FxRobot) {
        robot.interact { model.chooseTarget(english) }
        robot.interact { model.open("Hallo Welt.", markup = Markup.PLAIN) }

        robot.interact { node("translate-copy", Button::class.java).fire() }
        assertEquals("HALLO WELT.", fx { Clipboard.getSystemClipboard().string })
        robot.interact { node("translate-scratch", Button::class.java).fire() }
        robot.interact { markupItem("AsciiDoc").fire() }
        robot.interact { node("translate-scratch", Button::class.java).fire() }

        assertEquals(listOf("HALLO WELT." to "txt", "HALLO WELT." to "adoc"), scratches)
    }

    private fun markupItem(name: String) =
        fx { node("translate-markup", MenuButton::class.java).items.single { it.text == name } as RadioMenuItem }

    private fun toolbar() = fx { view.node.lookup(".translate-toolbar") as WrappingToolbar }

    @Test
    fun `the toolbar has the languages, quality with the markup menu, the status, then Copy with Scratch as groups`() {
        val groups =
            fx {
                val bar = toolbar()
                assertTrue((bar.leading + bar.trailing).all { it is ToolbarGroup }, "every entry is a ToolbarGroup")
                bar.groupNodes().map { group -> group.map { it.id } }
            }

        assertEquals(
            listOf(
                listOf("translate-source", "translate-target"),
                listOf("translate-quality", "translate-markup"),
                listOf("translate-status"),
                listOf("translate-copy", "translate-scratch"),
            ),
            groups,
        )
    }

    @Test
    fun `a changing status leaves the toolbar's width unchanged`() {
        val status = node("translate-status", Label::class.java)
        val width = fx { toolbar().prefWidth(-1.0) }

        val texts =
            listOf(
                "Translated",
                TranslateStatus.translating(12, 40),
                TranslateStatus.NOT_DETECTED,
                "Translation failed: " + "x".repeat(200),
                "",
            )
        for (text in texts) {
            fx {
                status.text = text
                assertEquals(width, toolbar().prefWidth(-1.0), "the toolbar's width with the status '$text'")
            }
        }
    }

    /** The text the status label's skin draws, after layout: cut with an ellipsis when it does not fit. */
    private fun rendered(text: String): String =
        fx {
            node("translate-status", Label::class.java).text = text
            node("translate-status", Label::class.java).drawnText()
        }

    @Test
    fun `the widest regular status is drawn whole, a longer text is cut with an ellipsis`() {
        assertEquals(TranslateStatus.NOT_DETECTED, rendered(TranslateStatus.NOT_DETECTED))
        assertEquals(TranslateStatus.translating(999, 999), rendered(TranslateStatus.translating(999, 999)))

        val failure = "Translation failed: " + "x".repeat(200)
        val drawn = rendered(failure)
        assertTrue(drawn.endsWith("...") && drawn.length < failure.length, drawn)
    }

    @Test
    fun `the status shows its whole text in a tooltip only while it has a text`() {
        val status = node("translate-status", Label::class.java)

        fx { status.text = "Translated" }
        assertEquals("Translated", fx { status.tooltip?.text })
        for (none in listOf("", null)) {
            fx { status.text = none }
            assertEquals(null, fx { status.tooltip }, "the text '$none'")
        }
    }

    @Test
    fun `the status is as wide as the widest regular status in its font, may shrink, and follows font and padding`() {
        val status = node("translate-status", Label::class.java)
        val statuses =
            listOf(
                TranslateStatus.CHOOSE_TARGET,
                TranslateStatus.NOT_DETECTED,
                TranslateStatus.TOO_LARGE,
                TranslateStatus.translating(999, 999),
            )
        fx {
            val widest = statuses.maxOf { Text(it).also { text -> text.font = status.font }.layoutBounds.width }
            assertEquals(Math.ceil(widest + status.insets.left + status.insets.right + 1.0), status.prefWidth(-1.0))
            assertEquals(0.0, status.minWidth(-1.0))

            val before = status.prefWidth(-1.0)
            status.padding = Insets(0.0, status.padding.right, 0.0, status.padding.left + 10.0)
            assertEquals(before + 10.0, status.prefWidth(-1.0), "with 10 px more padding")
            val rightPadded = status.prefWidth(-1.0)
            status.padding = Insets(0.0, status.padding.right + 10.0, 0.0, status.padding.left)
            assertEquals(rightPadded + 10.0, status.prefWidth(-1.0), "with 10 px more padding on the right")
            val padded = status.prefWidth(-1.0)
            status.font = Font.font(status.font.size * 2)
            assertTrue(status.prefWidth(-1.0) > padded, "with a bigger font")
        }
    }

    private fun press(
        target: javafx.scene.Node,
        code: KeyCode,
    ) = Event.fireEvent(target, KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false))

    @Test
    fun `Up and Down move the selection and Enter picks it, Escape closes without picking`(robot: FxRobot) {
        robot.interact { node("translate-target", Button::class.java).fire() }
        val search = node("translate-target-search", TextField::class.java)
        val list = node("translate-target-list", javafx.scene.control.ListView::class.java)

        robot.interact { press(search, KeyCode.DOWN) }
        assertEquals(1, fx { list.selectionModel.selectedIndex })
        robot.interact { press(search, KeyCode.DOWN) }
        robot.interact { press(search, KeyCode.UP) }
        assertEquals(1, fx { list.selectionModel.selectedIndex })
        robot.interact { press(search, KeyCode.ESCAPE) }
        assertFalse(fx { search.scene.window.isShowing })
        assertEquals(null, fx { model.target })

        robot.interact { node("translate-target", Button::class.java).fire() }
        robot.interact { press(search, KeyCode.DOWN) }
        robot.interact { press(search, KeyCode.ENTER) }
        assertEquals(english, fx { model.target })
    }

    @Test
    fun `the picker opens on the current choice, so Enter keeps it`(robot: FxRobot) {
        robot.interact { model.chooseTarget(swedish) }
        robot.interact { node("translate-target", Button::class.java).fire() }

        robot.interact { press(node("translate-target-search", TextField::class.java), KeyCode.ENTER) }

        assertEquals(swedish, fx { model.target })
    }

    @Test
    fun `a disposed view stops following the model, a newer one on the same model keeps following`(robot: FxRobot) {
        val stage = fx { Stage() }
        try {
            val second =
                fx {
                    TranslateView(model, SimpleStringProperty("")) { _, _ -> }.also {
                        // The text areas exist once the view is in a shown scene.
                        stage.scene = Scene(it.node as BorderPane, 600.0, 300.0)
                        stage.show()
                    }
                }
            WaitForAsyncUtils.waitForFxEvents()
            robot.interact { view.dispose() }
            robot.interact { model.chooseTarget(english) }
            robot.interact { model.open("Hallo Welt.", markup = Markup.PLAIN) }

            val secondOutput =
                fx {
                    (second.node.lookupAll(".styled-text-area")).map { it as GenericStyledArea<*, *, *> }[1].text
                }
            assertEquals("HALLO WELT.", secondOutput)
        } finally {
            robot.interact { stage.close() }
        }
        assertEquals("", fx { right.text })
    }

    @Test
    fun `disposing the tab disposes its view and calls onClose`(robot: FxRobot) {
        var closed = 0
        val tab = TranslateTab("Translate 7", view) { closed++ }
        assertEquals("Translate 7", tab.title.value)

        robot.interact { tab.dispose() }
        robot.interact { model.chooseTarget(english) }
        robot.interact { model.open("Hallo Welt.", markup = Markup.PLAIN) }

        assertEquals(1, closed)
        assertEquals("", fx { right.text }, "the disposed view no longer follows the model")
    }

    @Test
    fun `a click picks only on an entry, not on the list itself`(robot: FxRobot) {
        robot.interact { node("translate-target", Button::class.java).fire() }
        val list = node("translate-target-list", javafx.scene.control.ListView::class.java)

        fun click(target: javafx.scene.Node) =
            Event.fireEvent(
                target,
                MouseEvent(
                    MouseEvent.MOUSE_CLICKED,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    MouseButton.PRIMARY,
                    1,
                    false,
                    false,
                    false,
                    false,
                    true,
                    false,
                    false,
                    true,
                    false,
                    false,
                    null,
                ),
            )

        robot.interact { click(list) }
        assertEquals(null, fx { model.target })

        val cell =
            fx {
                list.lookupAll(".list-cell").map { it as javafx.scene.control.ListCell<*> }.first {
                    it.text ==
                        "English"
                }
            }
        robot.interact { click(cell) }
        assertEquals(english, fx { model.target })
    }
}
