package dev.sluide.editors.area

import com.sun.javafx.stage.WindowHelper
import dev.sluide.editors.core.ViewActivity
import javafx.application.ColorScheme
import javafx.beans.property.SimpleObjectProperty
import javafx.beans.property.SimpleStringProperty
import javafx.scene.Node
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.layout.Region
import javafx.scene.paint.Color
import javafx.scene.shape.Circle
import javafx.scene.shape.Rectangle
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * UI tests of what a tab header shows besides the title: the activity and attention markers, the read-only lock and the
 * icon. Needs a display, see the `uiTest` Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class TabHeaderMarkersUiTest : EditorAreaUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    /** A tab that is no file but shows an activity, like a Read Aloud reading. */
    private class BusyTab(
        name: String = "Busy tool",
        private val iconFactory: (() -> Node)? = null,
    ) : EditorTab {
        override val title = SimpleStringProperty(name)
        override val tooltip = name
        override val content = TextField()
        override val activity = SimpleObjectProperty(ViewActivity.NONE)

        override fun icon(): Node? = iconFactory?.invoke()
    }

    @Test
    fun `a file tab shows its view's activity as a marker before its title until it closes`(robot: FxRobot) {
        val viewer = BusyViewer()
        val area = areaWith(robot, viewer)
        robot.interact { area.open(textFile("build.busy")) }
        val view = viewer.views.single()
        val header = tabLabel(robot, "build.busy").parent

        // The style classes of the nodes before the title.
        fun markers() =
            header.childrenUnmodifiable
                .takeWhile { it !is Label }
                .flatMap { it.styleClass }
                .filter { it.startsWith("tab-activity-") }
        assertEquals(emptyList(), markers())

        robot.interact { view.activity.set(ViewActivity.RUNNING) }
        assertEquals(listOf("tab-activity-running"), markers())

        robot.interact { view.activity.set(ViewActivity.FAILED) }
        assertEquals(listOf("tab-activity-failed"), markers())
        assertEquals(listOf("build.busy"), tabTitles(robot))

        robot.interact { view.activity.set(ViewActivity.NONE) }
        assertEquals(emptyList(), markers())

        robot.interact { area.closeAll() }
        robot.interact { view.activity.set(ViewActivity.RUNNING) }
        assertEquals(emptyList(), markers(), "a closed tab's header no longer follows its view")
    }

    @Test
    fun `a file tab shows a lock with its tooltip before the title while its view is marked read-only`(robot: FxRobot) {
        val viewer = BusyViewer()
        val area = areaWith(robot, viewer)
        robot.interact { area.open(textFile("lib.busy")) }
        val view = viewer.views.single()
        val header = tabLabel(robot, "lib.busy").parent

        fun locks() = header.childrenUnmodifiable.filter { TAB_LOCK_STYLE_CLASS in it.styleClass }
        assertEquals(0, locks().size)

        view.lockMarkerText = "Encrypted, locked"
        val unlockedWidth = onFx { (header as Region).width }
        robot.interact { view.readOnlyMarked.set(true) }
        robot.interact { stage.scene.root.layout() }
        assertTrue(onFx { (header as Region).width } > unlockedWidth)
        assertEquals(1, locks().size)
        assertEquals(0, header.childrenUnmodifiable.indexOf(locks().single()))
        assertSame(header.childrenUnmodifiable[1], tabLabel(robot, "lib.busy"))
        val tooltip = locks().single().properties["javafx.scene.control.Tooltip"] as javafx.scene.control.Tooltip
        assertEquals("Encrypted, locked", tooltip.text)

        // Read again whenever the icon is shown, so a view can word it per state.
        view.lockMarkerText = "Unlocked"
        robot.interact { view.readOnlyMarked.set(false) }
        robot.interact { view.readOnlyMarked.set(true) }
        val second = locks().single().properties["javafx.scene.control.Tooltip"] as javafx.scene.control.Tooltip
        assertEquals("Unlocked", second.text)
        robot.interact { view.readOnlyMarked.set(false) }
        robot.interact { view.readOnlyMarked.set(true) }

        robot.interact { view.activity.set(ViewActivity.RUNNING) }
        assertEquals(1, locks().size, "the lock stays beside the activity marker")
        assertEquals(1, header.childrenUnmodifiable.indexOf(locks().single()), "the lock follows the activity marker")
        assertSame(header.childrenUnmodifiable[2], tabLabel(robot, "lib.busy"))

        robot.interact { view.readOnlyMarked.set(false) }
        assertEquals(0, locks().size)

        robot.interact { view.readOnlyMarked.set(true) }
        robot.interact { area.closeAll() }
        robot.interact { view.readOnlyMarked.set(false) }
        robot.interact { view.readOnlyMarked.set(true) }
        assertEquals(0, locks().size, "a closed tab's header no longer follows its view")
    }

    @Test
    fun `a tab that is no file shows its activity as a marker too`(robot: FxRobot) {
        val busy = BusyTab()
        robot.interact { editor.open(busy) }
        val header = tabLabel(robot, "Busy tool").parent

        fun markers() =
            header.childrenUnmodifiable
                .takeWhile { it !is Label }
                .flatMap { it.styleClass }
                .filter { it.startsWith("tab-activity-") }
        assertEquals(emptyList(), markers())

        robot.interact { busy.activity.set(ViewActivity.RUNNING) }
        assertEquals(listOf("tab-activity-running"), markers())
    }

    @Test
    fun `a tab with an icon shows it before its title and in the overflow menu, one without shows none`(
        robot: FxRobot,
    ) {
        robot.interact { editor.open(BusyTab("Plain")) }
        robot.interact { editor.open(BusyTab("Iconic") { Rectangle(16.0, 16.0) }) }
        val plainHeader = tabLabel(robot, "Plain").parent
        val iconicHeader = tabLabel(robot, "Iconic").parent

        assertEquals(emptyList(), plainHeader.childrenUnmodifiable.filter { TAB_ICON_STYLE_CLASS in it.styleClass })
        val children = iconicHeader.childrenUnmodifiable
        val icon = children.single { TAB_ICON_STYLE_CLASS in it.styleClass }
        assertIs<Rectangle>(icon)
        assertEquals(children.indexOf(icon) + 1, children.indexOf(tabLabel(robot, "Iconic")))

        robot.interact { editor.closeAll() }
        robot.interact { stage.width = 300.0 }
        robot.interact { editor.open(BusyTab("Iconic") { Rectangle(16.0, 16.0) }) }
        robot.interact { repeat(8) { editor.open(WarningTab("file-number-$it.txt", null)) } }
        val strip = editor.tabStrip
        robot.interact { strip.overflowMenu.show() }
        val graphics = strip.overflowMenu.items.associate { it.text to it.graphic }
        assertIs<Rectangle>(graphics["Iconic"], "the overflow item of the tab with an icon shows it")
    }

    /** The attention markers of the header of the tab [name], which all come before its title. */
    private fun attentionMarkers(
        robot: FxRobot,
        name: String,
    ): List<Node> {
        val header = tabLabel(robot, name).parent
        return onFx {
            header.childrenUnmodifiable.takeWhile { it !is Label }.filter { TAB_ATTENTION in it.styleClass }
        }
    }

    /** Gives the stage the focus or takes it, as the toolkit does; no window manager moves it on the test display. */
    private fun windowFocus(
        robot: FxRobot,
        focused: Boolean,
    ) = robot.interact { WindowHelper.setFocused(stage, focused) }

    @Test
    fun `a tab marked for attention shows one dot before its title until it is selected`(robot: FxRobot) {
        val waiting = BusyTab("Waiting")
        robot.interact {
            editor.open(waiting)
            editor.open(BusyTab("Front"))
        }
        windowFocus(robot, true)

        robot.interact {
            editor.markForAttention(waiting)
            editor.markForAttention(waiting)
        }
        val dot = attentionMarkers(robot, "Waiting").single()
        assertTrue(dot.isVisible && dot.isManaged)
        assertTrue(dot.boundsInParent.width > 0)

        // Beside the activity marker, which stays first, and it does not replace it.
        robot.interact { waiting.activity.set(ViewActivity.RUNNING) }
        val header = tabLabel(robot, "Waiting").parent
        assertEquals(
            listOf("tab-activity-running", TAB_ATTENTION),
            header.childrenUnmodifiable.takeWhile { it !is Label }.map { it.styleClass.first { c -> "tab-" in c } },
        )

        robot.interact { editor.select(waiting) }
        assertEquals(emptyList(), attentionMarkers(robot, "Waiting"))
    }

    @Test
    fun `the shown tab is marked only while the window has no focus, until it gets it again`(robot: FxRobot) {
        val shown = BusyTab("Shown")
        robot.interact { editor.open(shown) }
        windowFocus(robot, true)

        robot.interact { editor.markForAttention(shown) }
        assertEquals(emptyList(), attentionMarkers(robot, "Shown"))

        windowFocus(robot, false)
        robot.interact { editor.markForAttention(shown) }
        assertEquals(1, attentionMarkers(robot, "Shown").size)

        windowFocus(robot, true)
        assertEquals(emptyList(), attentionMarkers(robot, "Shown"))
    }

    @Test
    fun `a mark goes with its tab to a new header and ends when the tab closes`(robot: FxRobot) {
        val left = BusyTab("Left")
        val waiting = BusyTab("Waiting")
        robot.interact {
            editor.open(left)
            editor.openOnSide(waiting, right = true)
            editor.openOnSide(BusyTab("Front"), right = true)
            editor.select(editor.tabs.last())
        }
        windowFocus(robot, true)
        robot.interact { editor.markForAttention(waiting) }

        // Without tabs on the left, the right side's tabs become the left side's, with new headers.
        robot.interact { editor.close(left) }
        assertEquals(1, attentionMarkers(robot, "Waiting").size)

        robot.interact { editor.close(waiting) }
        robot.interact { editor.open(waiting) }
        robot.interact { editor.open(BusyTab("Other")) }
        assertEquals(emptyList(), attentionMarkers(robot, "Waiting"), "a closed tab is not marked when reopened")
    }

    @Test
    fun `the attention dot goes after an activity marker that is there already`(robot: FxRobot) {
        val waiting = BusyTab("Waiting")
        robot.interact {
            editor.open(waiting)
            editor.open(BusyTab("Front"))
            waiting.activity.set(ViewActivity.FAILED)
        }

        robot.interact { editor.markForAttention(waiting) }

        val header = tabLabel(robot, "Waiting").parent
        assertEquals(
            listOf("tab-activity-failed", TAB_ATTENTION),
            onFx {
                header.childrenUnmodifiable.takeWhile { it !is Label }.map { it.styleClass.first { c -> "tab-" in c } }
            },
        )
    }

    @Test
    fun `a header grows with each marker it gets, one attention dot per marked tab`(robot: FxRobot) {
        val first = BusyTab("First")
        val second = BusyTab("Second")
        robot.interact {
            editor.open(first)
            editor.open(second)
            editor.open(BusyTab("Front"))
        }
        val header = tabLabel(robot, "First").parent as Region

        /** The header's width once the strip has laid out what it was asked to. */
        fun widthAfter(change: () -> Unit): Double {
            robot.interact {
                change()
                stage.scene.root.applyCss()
                stage.scene.root.layout()
            }
            return onFx { header.width }
        }
        val plain = widthAfter {}

        val running = widthAfter { first.activity.set(ViewActivity.RUNNING) }
        assertTrue(running > plain, "activity: $running <= $plain")

        val marked = widthAfter { editor.markForAttention(first) }
        assertTrue(marked > running, "attention: $marked <= $running")

        robot.interact { editor.markForAttention(second) }
        assertEquals(1, attentionMarkers(robot, "First").size)
        assertEquals(1, attentionMarkers(robot, "Second").size)
    }

    @ParameterizedTest
    @CsvSource("LIGHT, 0xc77700", "DARK, 0xffb84d")
    fun `the attention dot is painted amber in both themes, not the failure red`(
        scheme: ColorScheme,
        expected: String,
        robot: FxRobot,
    ) {
        val waiting = BusyTab("Waiting")
        robot.interact {
            stage.scene.preferences.colorScheme = scheme
            editor.open(waiting)
            editor.open(BusyTab("Front"))
            editor.markForAttention(waiting)
            stage.scene.root.applyCss()
        }

        val dot = assertIs<Circle>(attentionMarkers(robot, "Waiting").single())

        assertEquals(Color.web(expected), onFx { dot.fill })
    }
}
