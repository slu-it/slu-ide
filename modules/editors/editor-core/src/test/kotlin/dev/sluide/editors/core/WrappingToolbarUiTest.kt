package dev.sluide.editors.core

import javafx.beans.property.SimpleBooleanProperty
import javafx.collections.FXCollections.observableArrayList
import javafx.geometry.Insets
import javafx.geometry.Orientation
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.ComboBox
import javafx.scene.control.CustomMenuItem
import javafx.scene.control.Label
import javafx.scene.control.MenuButton
import javafx.scene.control.RadioMenuItem
import javafx.scene.control.Separator
import javafx.scene.control.SplitMenuButton
import javafx.scene.control.TextField
import javafx.scene.control.ToggleButton
import javafx.scene.control.ToggleGroup
import javafx.scene.layout.BorderPane
import javafx.scene.layout.Pane
import javafx.scene.layout.Region
import javafx.scene.layout.StackPane
import javafx.scene.layout.VBox
import javafx.scene.paint.Color
import javafx.scene.text.Font
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.kordamp.ikonli.javafx.FontIcon
import org.kordamp.ikonli.materialdesign2.MaterialDesignW
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * [WrappingToolbar] laid out by its parents (ADR 0135): the height a `BorderPane` and a `VBox` give it for a width, CSS
 * and the separators' look need a scene; where the rows put each unit is [ToolbarRowsTest]'s.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class WrappingToolbarUiTest {
    private val root = StackPane()

    @TempDir
    lateinit var dir: Path

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(root, 500.0, 300.0)
        stage.show()
    }

    private fun box(
        width: Double,
        minWidth: Double = width,
    ) = Region().apply {
        setPrefSize(width, 20.0)
        setMinSize(minWidth, 20.0)
    }

    private fun toolbar(
        leading: List<Node>,
        trailing: List<Node> = emptyList(),
    ) = WrappingToolbar().apply {
        padding = Insets(2.0, 6.0, 2.0, 6.0)
        this.leading.setAll(leading)
        this.trailing.setAll(trailing)
    }

    /** Shows [pane] at most [width] wide and lays it out. */
    private fun show(
        robot: FxRobot,
        pane: Region,
        width: Double,
    ) = robot.interact {
        pane.maxWidth = width
        root.children.setAll(pane)
        root.applyCss()
        root.layout()
    }

    @Test
    fun `in a BorderPane, also inside a VBox, a narrow toolbar takes a second row and the content moves down`(
        robot: FxRobot,
    ) {
        for (inVBox in listOf(false, true)) {
            val trailing = box(80.0)
            val toolbar = toolbar(listOf(box(100.0), box(100.0)), listOf(trailing))
            val content = Region()
            val pane = BorderPane(content).apply { top = if (inVBox) VBox(toolbar) else toolbar }

            show(robot, pane, 400.0)
            assertEquals(24.0, toolbar.height, "one row, inVBox=$inVBox")
            assertEquals(24.0, content.layoutY)
            assertEquals(394.0, trailing.boundsInParent.maxX, "at the right inset")
            assertEquals(2.0, trailing.boundsInParent.minY)

            show(robot, pane, 250.0)
            assertEquals(46.0, toolbar.height, "two rows 2 apart, inVBox=$inVBox")
            assertEquals(46.0, content.layoutY, "below the second row")
            assertEquals(244.0, trailing.boundsInParent.maxX, "still at the right end of the first row")
            assertEquals(2.0, trailing.boundsInParent.minY)
        }
    }

    @Test
    fun `unmanaged nodes take no place and the minimum width is the widest node's`(robot: FxRobot) {
        val first = box(100.0, minWidth = 30.0)
        val hidden = box(200.0, minWidth = 200.0).apply { isManaged = false }
        val second = box(100.0, minWidth = 50.0)
        val toolbar = toolbar(listOf(first, hidden), listOf(second))

        show(robot, toolbar, 400.0)

        val (minWidth, prefWidth) =
            WaitForAsyncUtils.asyncFx<Pair<Double, Double>> { toolbar.minWidth(-1.0) to toolbar.prefWidth(-1.0) }.get()
        assertEquals(6.0 + 50.0 + 6.0, minWidth, "the widest managed node's, plus the insets")
        assertEquals(6.0 + 100.0 + 12.0 + 100.0 + 6.0, prefWidth, "one row, the groups 12 apart")
        assertEquals(6.0, first.layoutX)
        assertEquals(294.0, second.layoutX)
    }

    @Test
    fun `gaps come from the stylesheet, items added later are laid out in the rows, margins apply`(robot: FxRobot) {
        val sheet = dir.resolve("toolbar.css")
        sheet.writeText(".test-toolbar { -fx-hgap: 7; -fx-vgap: 5; }")
        val first = box(100.0)
        val toolbar =
            toolbar(listOf(first)).apply {
                styleClass += "test-toolbar"
                stylesheets += sheet.toUri().toString()
            }
        show(robot, toolbar, 400.0)
        assertEquals(7.0, toolbar.hgap)
        assertEquals(5.0, toolbar.vgap)

        val added = box(100.0)
        robot.interact {
            toolbar.leading += added
            toolbar.layout()
        }
        assertEquals(listOf<Node>(first, added), toolbar.childrenUnmodifiable.toList())
        assertEquals(6.0 + 100.0 + 7.0, added.layoutX)

        show(robot, toolbar, 200.0)
        assertEquals(6.0, added.layoutX, "wrapped")
        assertEquals(2.0 + 20.0 + 5.0, added.layoutY, "the vgap below the first row")

        val margined = box(50.0)
        robot.interact {
            WrappingToolbar.setMargin(margined, Insets(0.0, 0.0, 0.0, 12.0))
            toolbar.leading += margined
        }
        show(robot, toolbar, 400.0)
        assertEquals(6.0 + 100.0 + 7.0 + 100.0 + 7.0 + 12.0, margined.layoutX, "the left margin after the hgap")
        show(robot, toolbar, 130.0)
        assertEquals(6.0, margined.layoutX, "starting a row, without its left margin")
        assertEquals(2.0 + 2 * (20.0 + 5.0), margined.layoutY, "on the third row")
    }

    @Test
    fun `a separator at the end of a row is hidden, one between nodes shows`(robot: FxRobot) {
        val between = Separator(Orientation.VERTICAL)
        val atEnd = Separator(Orientation.VERTICAL)
        val toolbar = toolbar(listOf(box(100.0), between, box(100.0), atEnd, box(100.0)))

        show(robot, toolbar, 260.0)

        assertTrue(between.width > 0.0)
        assertEquals(1.0, between.opacity)
        assertEquals(0.0, atEnd.width)
        assertEquals(0.0, atEnd.opacity, "hidden by the user-agent stylesheet")
        assertTrue(atEnd.isVisible && atEnd.isManaged, "visible and managed stay the callers'")

        show(robot, toolbar, 400.0)
        assertTrue(atEnd.width > 0.0)
        assertEquals(1.0, atEnd.opacity, "shown again between nodes")

        show(robot, toolbar, 260.0)
        assertEquals(0.0, atEnd.opacity)
        robot.interact { toolbar.leading -= atEnd }
        show(robot, VBox(atEnd), 400.0)
        assertTrue(atEnd.pseudoClassStates.none { it.pseudoClassName == "row-edge" }, "cleared when removed")
        assertEquals(1.0, atEnd.opacity, "shown elsewhere")
    }

    @Test
    fun `toggle buttons of one group wrap together, with margins and the hgap, and are not shrunk`(robot: FxRobot) {
        val group = ToggleGroup()
        val toggles = List(3) { ToggleButton("T$it").apply { toggleGroup = group } }
        val separator = Separator(Orientation.VERTICAL)
        val toolbar = toolbar(listOf(separator), toggles).apply { hgap = 2.0 }
        robot.interact { WrappingToolbar.setMargin(toggles[1], Insets(0.0, 3.0, 0.0, 5.0)) }
        show(robot, toolbar, 400.0)
        val widths = toggles.map { it.width }
        assertEquals(
            394.0,
            toggles.last().boundsInParent.maxX,
            0.5,
            "the run, as wide as its toggles and gaps, ends at the right inset",
        )
        val total = widths.sum() + 2 * 2.0 + 5.0 + 3.0

        show(robot, toolbar, 12.0 + total - widths.last() / 2)

        assertEquals(1, toggles.map { it.layoutY }.distinct().size, "one row, though two would fit")
        assertEquals(widths, toggles.map { it.width }, "not shrunk")
        assertEquals(toggles[0].layoutX + widths[0] + 2.0 + 5.0, toggles[1].layoutX)
        assertEquals(toggles[1].layoutX + widths[1] + 3.0 + 2.0, toggles[2].layoutX)

        show(robot, toolbar, 12.0 + total / 2)
        assertEquals(widths, toggles.map { it.width }, "not shrunk on a toolbar narrower than the group")
    }

    /** Runs [block] on the FX thread and returns its value: layout values are read there. */
    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    /** The toolbar's dividers that show. */
    private fun dividers(toolbar: WrappingToolbar) =
        toolbar.childrenUnmodifiable.filter { "toolbar-divider" in it.styleClass && it.isVisible }

    /** Whether [group] shows its compact form's container and hides its full form's, read on the FX thread. */
    private fun showsCompact(group: ToolbarGroup): Boolean =
        fx {
            val fullForm = group.fullNodes.first().parent
            val compactForm = group.compactNodes.first().parent
            check(fullForm.isVisible != compactForm.isVisible) { "exactly one form shows" }
            check(fullForm.isManaged == fullForm.isVisible && compactForm.isManaged == compactForm.isVisible)
            compactForm.isVisible
        }

    @Test
    fun `groups are the group gap apart with a divider centred in the gap, plain nodes keep the hgap`(robot: FxRobot) {
        val first = ToolbarGroup(listOf(box(50.0)))
        val second = ToolbarGroup(listOf(box(60.0)))
        val plain = box(30.0)
        val last = box(30.0)
        val toolbar = toolbar(listOf(first, second, plain, last))

        show(robot, toolbar, 400.0)

        assertTrue("wrapping-toolbar" in toolbar.styleClass && "toolbar-group" in first.styleClass)
        assertEquals(listOf(6.0, 72.0, 148.0, 178.0), fx { listOf(first, second, plain, last).map { it.layoutX } })
        val shown = fx { dividers(toolbar).map { it as Region } }
        assertEquals(2, shown.size, "none between the plain nodes")
        val bounds = fx { shown.map { it.boundsInParent } }
        for ((divider, centre) in bounds.zip(listOf(64.0, 140.0))) {
            assertEquals(centre, divider.centerX, 0.5, "in the middle of the gap, snapped to a pixel")
        }
        assertEquals(listOf(1.0, 12.0), listOf(bounds[0].width, bounds[0].height))
        assertEquals(6.0, bounds[0].minY, "60% of the 20 px row, centred")
        val fill =
            fx {
                shown[0]
                    .background
                    ?.fills
                    ?.singleOrNull()
                    ?.fill
            }
        assertEquals(Color.web("#333333"), fill, "Modena's -fx-text-base-color on its light base")
        assertEquals(0.25, fx { shown[0].opacity }, "faint")

        val sheet = dir.resolve("groups.css")
        sheet.writeText(".wrapping-toolbar { -fx-group-gap: 10; }")
        robot.interact { toolbar.stylesheets += sheet.toUri().toString() }
        show(robot, toolbar, 400.0)
        assertEquals(66.0, fx { second.layoutX }, "the group gap from the stylesheet")
    }

    @Test
    fun `dividers hide at a row's end and a group without managed full nodes takes no room, not even compact`(
        robot: FxRobot,
    ) {
        val hidden = box(40.0).apply { isManaged = false }
        val empty =
            ToolbarGroup(listOf(hidden), listOf(Button("A zoom menu wider than 100 px")), ToolbarGroup.Rank.ZOOM)
        val groups = List(3) { ToolbarGroup(listOf(box(100.0))) }
        val toolbar = toolbar(listOf(groups[0], empty) + groups.drop(1))

        show(robot, toolbar, 228.0)

        assertEquals(listOf(6.0, 122.0, 6.0), fx { groups.map { it.layoutX } }, "two on the first row, one below")
        assertEquals(1, fx { dividers(toolbar).size }, "only between the two groups of the first row")
        assertEquals(0.0, fx { empty.width })
        assertFalse(fx { empty.compactProperty.get() }, "a hidden feature is not compacted")
        assertEquals(6.0 + 100.0 + 6.0, fx { toolbar.minWidth(-1.0) }, "its compact form counts neither")

        robot.interact {
            hidden.isManaged = true
            root.layout()
        }
        assertTrue(fx { empty.width } > 0.0, "shown, it takes room")
        robot.interact {
            hidden.isManaged = false
            root.layout()
        }
        assertEquals(0.0, fx { empty.width }, "hidden again, it keeps no stale width")
    }

    @Test
    fun `controls take the system font, also inside a view that sets the editor's monospace font`(robot: FxRobot) {
        val button = Button("Format")
        val itemLabel = Label("Bold")
        val menu = MenuButton("Menu").apply { items += CustomMenuItem(itemLabel) }
        val toolbar = toolbar(listOf(ToolbarGroup(listOf(button, menu))))
        val view = VBox(toolbar).apply { style = "-fx-font-family: monospace;" }

        show(robot, view, 300.0)
        robot.interact { menu.show() }

        assertEquals(Font.getDefault().family, fx { button.font.family })
        // The Format menu's rows are CustomMenuItems: their labels take the font through the menu's owner.
        assertEquals(Font.getDefault().family, fx { itemLabel.font.family }, "in the menu's popup too")
        robot.interact { menu.hide() }
    }

    @Test
    fun `a group shows its compact form below the width that fits it full and its full form again when wider`(
        robot: FxRobot,
    ) {
        val visible = SimpleBooleanProperty(true)
        val full = box(200.0).apply { visibleProperty().bind(visible) }
        val compact = Button("Compact")
        val group = ToolbarGroup(listOf(full), listOf(compact), ToolbarGroup.Rank.ZOOM)
        val toolbar = toolbar(listOf(box(100.0, minWidth = 10.0), group), listOf(ToolbarGroup(listOf(box(40.0)))))

        // 100 + group gap 16 + 200, the sides 16 apart (the group gap), 40, insets 2 * 6.
        show(robot, toolbar, 384.0)
        assertFalse(fx { group.compactProperty.get() })
        assertFalse(showsCompact(group))
        assertEquals(200.0, fx { group.width })
        val (minWidth, compactWidth) = fx { toolbar.minWidth(-1.0) to toolbar.snapSizeX(compact.prefWidth(-1.0)) }
        assertEquals(6.0 + compactWidth + 6.0, minWidth, "the widest unit in its narrowest form")

        show(robot, toolbar, 383.0)
        assertTrue(fx { group.compactProperty.get() })
        assertTrue(showsCompact(group))
        val compactShownWidth = fx { compact.width }
        assertTrue(compactShownWidth > 20.0, "measured with CSS while it was hidden: $compactShownWidth")
        assertEquals(compactShownWidth, fx { group.width })
        assertEquals(122.0, fx { group.layoutX })
        assertTrue(
            fx { full.isVisible && full.visibleProperty().isBound && full.isManaged },
            "the caller's own",
        )
        val height = fx { toolbar.prefHeight(383.0) }
        assertTrue(height < 40.0, "one row: $height")

        show(robot, toolbar, 384.0)
        assertFalse(fx { group.compactProperty.get() }, "full again")
        assertFalse(showsCompact(group))
        assertEquals(200.0, fx { group.width })

        show(robot, toolbar, 300.0)
        assertTrue(fx { group.compactProperty.get() })
        robot.interact {
            toolbar.leading -= group
            root.children.setAll(VBox(group))
        }
        assertFalse(fx { group.compactProperty.get() }, "full outside a toolbar")
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `every control kind is 24 px high, also under a module stylesheet that sets its padding`(
        authorPadding: Boolean,
        robot: FxRobot,
    ) {
        val icon = FontIcon(MaterialDesignW.WRAP)
        val button = Button("Run")
        val controls =
            listOf(
                button,
                ToggleButton(null, icon),
                MenuButton("Export"),
                // Its style class is only split-menu-button, not menu-button (Compose's Up and Down).
                SplitMenuButton().apply { text = "Up" },
                ComboBox(observableArrayList("a")),
                TextField("x"),
            )
        val toolbar = toolbar(controls.take(2), listOf(ToolbarGroup(controls.drop(2))))
        if (authorPadding) {
            val sheet = dir.resolve("padding.css")
            sheet.writeText(
                ".button, .toggle-button, .menu-button, .split-menu-button, .combo-box-base, .text-field { -fx-padding: 6 10; }",
            )
            robot.interact { toolbar.stylesheets += sheet.toUri().toString() }
        }

        show(robot, BorderPane(Region()).apply { top = toolbar }, 400.0)

        assertEquals(List(controls.size) { 24.0 }, controls.map { it.height }, "authorPadding=$authorPadding")
        if (!authorPadding) {
            assertEquals(Insets(2.0, 10.0, 2.0, 10.0), button.padding, "the shared look")
            assertEquals(0.9 * Font.getDefault().size, button.font.size, 0.01)
            assertEquals(Color.web("#333333"), icon.iconColor, "the text colour")
        }
    }

    @Test
    fun `a toggle menu mirrors the selection of its toggles both ways and modeGroup makes it their compact form`(
        robot: FxRobot,
    ) {
        val toggleGroup = ToggleGroup()
        val toggles =
            listOf(
                "Source",
                "Split",
                "Preview",
            ).map { ToggleButton(it).apply { this.toggleGroup = toggleGroup } }
        toggles[0].isSelected = true

        val menu = WaitForAsyncUtils.asyncFx<MenuButton> { toggleMenu(toggles) }.get()
        val items = menu.items.map { it as RadioMenuItem }
        assertEquals(listOf("Source", "Split", "Preview"), items.map { it.text })
        assertEquals("Source", menu.text)
        assertEquals(listOf(true, false, false), items.map { it.isSelected })
        assertFalse(menu.isFocusTraversable)
        assertTrue("toggle-menu" in menu.styleClass)
        assertTrue(items.all { it.toggleGroup != null && it.toggleGroup === items[0].toggleGroup }, "one radio group")
        assertTrue(items.all { it.accelerator == null }, "no key fires twice")

        robot.interact { toggles[2].isSelected = true }
        assertEquals("Preview", menu.text)
        assertEquals(listOf(false, false, true), items.map { it.isSelected })

        robot.interact {
            // What the menu's skin does on a click on a radio item of a toggle group (ContextMenuContent): select, fire.
            items[1].isSelected = true
            items[1].fire()
        }
        assertEquals(listOf(false, true, false), toggles.map { it.isSelected })
        assertEquals("Split", menu.text)

        val modes = WaitForAsyncUtils.asyncFx<ToolbarGroup> { modeGroup(toggles) }.get()
        assertEquals(toggles, modes.fullNodes)
        assertEquals(ToolbarGroup.Rank.MODES, modes.compactRank)
        assertEquals("Split", (modes.compactNodes.single() as MenuButton).text)
        robot.interact { toggleGroup.selectToggle(null) }
        assertEquals("", menu.text, "no toggle selected")
        val iconOnly = ToggleButton(null, FontIcon(MaterialDesignW.WRAP)).apply { isSelected = true }
        assertEquals("", WaitForAsyncUtils.asyncFx<String> { toggleMenu(listOf(iconOnly)).text }.get(), "no text")
    }

    /** A region of exactly [width] by [height]. */
    private fun fixed(
        width: Double,
        height: Double,
    ) = Region().apply {
        setMinSize(width, height)
        setPrefSize(width, height)
        setMaxSize(width, height)
    }

    @Test
    fun `the minimum and preferred widths count margins, the hgap and the group gap`(robot: FxRobot) {
        val first = box(40.0)
        val group = ToolbarGroup(listOf(box(30.0)))
        val toolbar = toolbar(listOf(first, box(20.0), group), listOf(box(50.0, minWidth = 10.0))).apply { hgap = 3.0 }
        robot.interact {
            WrappingToolbar.setMargin(first, Insets(0.0, 7.0, 0.0, 0.0))
            WrappingToolbar.setMargin(group, Insets(0.0, 2.0, 0.0, 5.0))
        }

        show(robot, toolbar, 400.0)

        // 40 + 7, hgap 3, 20, group gap 16 + 5, 30 + 2, side gap 16, 50, insets 2 * 6.
        assertEquals(201.0, fx { toolbar.prefWidth(-1.0) })
        assertEquals(6.0 + 47.0 + 6.0, fx { toolbar.minWidth(-1.0) }, "the widest node with its right margin")
        assertEquals(6.0 + 91.0, fx { group.layoutX }, "after the group gap and its left margin")
        assertEquals("groupGap", toolbar.groupGapProperty().name)
        robot.interact { toolbar.groupGap = 10.0 }
        assertEquals(201.0 - 6.0 - 4.0, fx { toolbar.prefWidth(-1.0) }, "group gap 10, side gap 12")
    }

    @Test
    fun `the sides are twice the hgap, at least 12 px and with managed groups at least the group gap apart`(
        robot: FxRobot,
    ) {
        val left = ToolbarGroup(listOf(box(100.0)))
        val right = ToolbarGroup(listOf(box(100.0)))
        val toolbar = toolbar(listOf(left), listOf(right))

        show(robot, toolbar, 228.0) // 6 + 100 + 16 + 100 + 6
        assertEquals(fx { right.layoutY }, fx { left.layoutY }, "one row")
        show(robot, toolbar, 227.0)
        assertTrue(fx { left.layoutY > right.layoutY }, "the leading group wrapped below")
        robot.interact { toolbar.hgap = 10.0 }
        assertEquals(6.0 + 100.0 + 20.0 + 100.0 + 6.0, fx { toolbar.prefWidth(-1.0) }, "twice the hgap")

        val unmanaged = ToolbarGroup(listOf(box(10.0))).apply { isManaged = false }
        val plain = toolbar(listOf(box(100.0), unmanaged), listOf(box(100.0)))
        show(robot, plain, 400.0)
        assertEquals(6.0 + 100.0 + 12.0 + 100.0 + 6.0, fx { plain.prefWidth(-1.0) }, "an unmanaged group counts not")
    }

    @Test
    fun `a row is as high as its tallest node with its margins, a group in the form chosen for the width`(
        robot: FxRobot,
    ) {
        val tall = fixed(100.0, 30.0)
        val toolbar = toolbar(listOf(tall, box(100.0)))
        robot.interact { WrappingToolbar.setMargin(tall, Insets(4.0, 0.0, 2.0, 0.0)) }
        show(robot, toolbar, 150.0)
        assertEquals(
            2.0 + 36.0 + 2.0 + 20.0 + 2.0,
            fx { toolbar.prefHeight(150.0) },
            "the first row 4 + 30 + 2, the second 20",
        )

        val label = Label("one two three").apply { isWrapText = true }
        val wrapping = toolbar(listOf(label))
        show(robot, wrapping, 400.0)
        val oneLine = fx { wrapping.snapSizeY(label.prefHeight(wrapping.snapSizeX(label.prefWidth(-1.0)))) }
        assertEquals(
            2.0 + oneLine + 2.0,
            fx { wrapping.prefHeight(400.0) },
            "a wrapping label asked at the width it gets",
        )

        val group = ToolbarGroup(listOf(box(100.0)), listOf(fixed(30.0, 40.0)), ToolbarGroup.Rank.ZOOM)
        val grouped = toolbar(listOf(group), listOf(box(100.0)))
        show(robot, grouped, 400.0)
        assertEquals(2.0 + 20.0 + 2.0, fx { grouped.prefHeight(228.0) }, "full fits: 100 + 16 + 100")
        assertEquals(2.0 + 40.0 + 2.0, fx { grouped.prefHeight(227.0) }, "compact, though it shows full now")
        assertFalse(fx { group.compactProperty.get() })
    }

    @Test
    fun `dividers show on every row and the toolbar keeps two per group`(robot: FxRobot) {
        val groups = List(4) { ToolbarGroup(listOf(if (it < 2) box(100.0) else fixed(100.0, 30.0))) }
        val toolbar = toolbar(groups)

        show(robot, toolbar, 228.0)

        val bounds = fx { dividers(toolbar).map { it.boundsInParent } }
        assertEquals(listOf(6.0, 2.0 + 20.0 + 2.0 + 6.0), bounds.map { it.minY }, "one on each row, centred in it")
        assertEquals(listOf(12.0, 18.0), bounds.map { it.height }, "60% of each row's height, 20 and 30")

        fun pool() = fx { toolbar.childrenUnmodifiable.count { "toolbar-divider" in it.styleClass } }
        assertEquals(8, pool())
        robot.interact { toolbar.leading.removeAll(groups.drop(2)) }
        assertEquals(4, pool())
    }

    @Test
    fun `the group of the lower rank compacts first, wherever it stands`(robot: FxRobot) {
        val zoom = ToolbarGroup(listOf(box(100.0)), listOf(box(20.0)), ToolbarGroup.Rank.ZOOM)
        val reading = ToolbarGroup(listOf(box(100.0)), listOf(box(20.0)), ToolbarGroup.Rank.READ_ALOUD)
        val toolbar = toolbar(listOf(zoom, reading))

        show(robot, toolbar, 227.0) // full: 6 + 100 + 16 + 100 + 6

        assertEquals(listOf(false, true), fx { listOf(zoom, reading).map { it.compactProperty.get() } })
    }

    @Test
    fun `a group places its nodes 2 px apart, a subgroup 6 px, centred, inside its own and its forms' padding`(
        robot: FxRobot,
    ) {
        val first = fixed(10.0, 20.0)
        val inner = fixed(20.0, 10.0)
        val innerTall = fixed(10.0, 16.0)
        val last = fixed(30.0, 30.0)
        // Without a maximum it is stretched to the content's height; with a minimum over its preference it overflows.
        val stretched = Region().apply { setPrefSize(10.0, 10.0) }
        val raised =
            Region().apply {
                setMinSize(10.0, 34.0)
                setPrefSize(10.0, 30.0)
                setMaxSize(10.0, 34.0)
            }
        val compact = fixed(15.0, 15.0)
        val nodes = listOf(first, toolbarSubgroup(inner, innerTall), last, stretched, raised)
        val group = ToolbarGroup(nodes, listOf(compact)).apply { padding = Insets(1.0, 2.0, 3.0, 4.0) }
        val sheet = dir.resolve("forms.css")
        sheet.writeText(".toolbar-group-full { -fx-padding: 5 6 7 8; }")
        robot.interact {
            group.stylesheets += sheet.toUri().toString()
            root.children.setAll(Pane(group))
            root.applyCss()
            root.layout()
        }

        fun place(node: Node) =
            fx { group.sceneToLocal(node.localToScene(node.boundsInLocal)) }.let {
                listOf(it.minX, it.minY, it.width, it.height)
            }

        // Offsets 0, 16 (subgroup), 54 (after it), 86, 98; the content 108 by 30; padding 4 + 8 left, 1 + 5 top.
        assertEquals(listOf(12.0, 11.0, 10.0, 20.0), place(first))
        assertEquals(listOf(28.0, 16.0, 20.0, 10.0), place(inner), "the subgroup centres its nodes")
        assertEquals(listOf(50.0, 13.0, 10.0, 16.0), place(innerTall))
        assertEquals(listOf(66.0, 6.0, 30.0, 30.0), place(last))
        assertEquals(listOf(98.0, 6.0, 10.0, 30.0), place(stretched))
        assertEquals(listOf(110.0, 4.0, 10.0, 34.0), place(raised))
        val sizes =
            fx {
                listOf(group.minWidth(-1.0), group.prefWidth(-1.0), group.minHeight(-1.0), group.prefHeight(-1.0))
            }
        assertEquals(listOf(128.0, 128.0, 46.0, 46.0), sizes, "108 + 4 + 2 + 8 + 6, 30 + 1 + 3 + 5 + 7")
        assertEquals(46.0, fx { group.maxHeight(-1.0) })

        robot.interact {
            group.setCompact(true)
            root.layout()
        }
        assertEquals(listOf(4.0, 1.0, 15.0, 15.0), place(compact), "the compact form, without the full one's padding")
        assertEquals(4.0 + 15.0 + 2.0, fx { group.prefWidth(-1.0) })
        assertEquals(0.0, fx { ToolbarGroup(emptyList()).prefWidth(-1.0) }, "no nodes, no width")
    }
}
