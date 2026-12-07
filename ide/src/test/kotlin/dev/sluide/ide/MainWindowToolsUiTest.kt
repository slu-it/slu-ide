package dev.sluide.ide

import dev.sluide.coloring.color.CssColor
import dev.sluide.editors.area.EditorTab
import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.ide.compare.FileComparisonTab
import dev.sluide.ide.files.UnsavedChoice
import javafx.beans.property.SimpleStringProperty
import javafx.event.Event
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.MenuBar
import javafx.scene.control.MenuItem
import javafx.scene.control.TextArea
import javafx.scene.control.TreeCell
import javafx.scene.input.ContextMenuEvent
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.stage.Stage
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * UI tests of the main window: settings, terminals and the Docker sandbox menu. Needs a display, see the `uiTest`
 * Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowToolsUiTest : MainWindowUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    @Test
    fun `offers File - Settings with Ctrl+Comma, which opens the settings dialog`(robot: FxRobot) {
        val settings = fileMenuItem(robot, "Settings…")
        assertEquals("Settings…", settings.text)
        val accelerator = settings.accelerator as KeyCodeCombination
        assertEquals(KeyCode.COMMA, accelerator.code)
        assertEquals(KeyCombination.ModifierValue.DOWN, accelerator.shortcut)

        var shownFor: Stage? = null
        mainWindow.showSettings = { shownFor = it }
        robot.interact { settings.fire() }
        assertEquals(stage, shownFor)
    }

    // Here and not in MainWindowProjectSettingsUiTest: this fixture window has no project settings pages.
    @Test
    fun `File - Project Settings stays disabled and show does nothing while no module offers a page`(robot: FxRobot) {
        robot.interact { projectService.open(project) }
        var opened = 0
        mainWindow.showProjectSettings = { opened++ }

        robot.interact { projectSettings.show(null) }

        assertTrue(fileMenuItem(robot, "Project Settings…").isDisable)
        assertEquals(0, opened)
    }

    @Test
    fun `Open in Terminal in the explorer opens a terminal tab in the clicked folder`(robot: FxRobot) {
        val sub = project.resolve("sub").createDirectories()
        robot.interact { projectService.open(project) }
        val cell =
            robot
                .lookup(".tree-cell")
                .queryAllAs(TreeCell::class.java)
                .single { (it.item as? Path)?.name == "sub" }
        robot.interact {
            Event.fireEvent(
                cell,
                ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 1.0, 1.0, 1.0, 1.0, false, null),
            )
        }
        val item = fileExplorer.contextMenu.items.single { it.text == "Open in Terminal" }
        robot.interact { fileExplorer.contextMenu.hide() }

        robot.interact { item.fire() }

        assertEquals(listOf("Terminal 1"), tabTitles(robot))
        assertEquals("Terminal in $sub", checkNotNull(editorArea.selectedTab).tooltip)
    }

    @Test
    fun `Compare Files in the explorer opens one comparison tab per pair, left the upper file`(robot: FxRobot) {
        val a = project.resolve("a.txt").apply { writeText("one\ntwo\n") }
        val b = project.resolve("b.txt").apply { writeText("one\n2\n") }
        robot.interact { projectService.open(project) }
        val cell =
            robot
                .lookup(".tree-cell")
                .queryAllAs(TreeCell::class.java)
                .single { (it.item as? Path)?.name == "b.txt" }
        robot.interact {
            fileExplorer.selectionModel.clearSelection()
            fileExplorer.root.children
                .single { it.value == project }
                .children
                .filter { it.value == a || it.value == b }
                .sortedByDescending { it.value.name }
                .forEach { fileExplorer.selectionModel.select(it) }
            Event.fireEvent(
                cell,
                ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 1.0, 1.0, 1.0, 1.0, false, null),
            )
        }
        val item = fileExplorer.contextMenu.items.single { it.text == "Compare Files" }
        robot.interact { fileExplorer.contextMenu.hide() }

        fun <T> onFx(read: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { read() }).get()

        fun comparisonTabs() = onFx { editorArea.tabs.filterIsInstance<FileComparisonTab>() }

        fun waitUntil(condition: () -> Boolean) = WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { onFx(condition) }

        val errors = CopyOnWriteArrayList<String>()
        mainWindow.showError = { _, message -> errors += message }
        robot.interact { item.fire() }
        waitUntil { errors.isNotEmpty() || editorArea.tabs.any { it is FileComparisonTab } }
        assertEquals(emptyList(), errors)

        val tab = comparisonTabs().single()
        assertEquals("a.txt ↔ b.txt", onFx { tab.title.value })
        assertEquals("one\ntwo\n", onFx { tab.comparison.leftText })
        assertEquals(tab, onFx { editorArea.selectedTab })

        // Swap Sides shows the swapped comparison in a new view, which can swap back.
        fun swap() = robot.interact { (tab.content.lookup(".diff-swap") as Button).fire() }
        swap()
        assertEquals("b.txt ↔ a.txt", onFx { tab.title.value })
        assertEquals("one\n2\n", onFx { tab.comparison.leftText })
        swap()
        assertEquals("a.txt ↔ b.txt", onFx { tab.title.value })
        swap()

        // Comparing again reads the files again and keeps the tab's sides.
        val swapped = onFx { tab.comparison }
        robot.interact { item.fire() }
        waitUntil { tab.comparison !== swapped }
        assertEquals(1, comparisonTabs().size)
        assertEquals("b.txt ↔ a.txt", onFx { tab.title.value })
        assertEquals("one\n2\n", onFx { tab.comparison.leftText })

        swap()
        assertEquals("a.txt ↔ b.txt", onFx { tab.title.value })
        assertEquals("one\ntwo\n", onFx { tab.comparison.leftText })
    }

    @Test
    fun `a new terminal opens as a tab in the project folder, disposing the window ends it`(robot: FxRobot) {
        robot.interact { projectService.open(project) }

        robot.interact { menu(robot, "Terminal").items.single().fire() }

        assertEquals(listOf("Terminal 1"), tabTitles(robot))
        val tab = checkNotNull(editorArea.selectedTab)
        assertEquals("Terminal in $project", tab.tooltip)

        robot.interact { mainWindow.dispose() }
        assertEquals(emptyList(), tabTitles(robot))
        assertEquals(0, terminals.openCount)
        assertEquals(0, fileExplorer.root?.children?.size ?: 0)
    }

    @Test
    fun `the code intelligence's environment banner opens its command as a named terminal tab`(robot: FxRobot) {
        val sub = project.resolve("backend").createDirectories()
        robot.interact { projectService.open(project) }

        robot.interact {
            codeIntelligences.single().intelligence.runInTerminal(sub, "uv sync (backend)", "echo done")
        }

        // The command may already have ended: the tab then says "(exited)".
        assertTrue(tabTitles(robot).single().startsWith("uv sync (backend)"), tabTitles(robot).toString())
        assertEquals("Terminal in $sub: echo done", checkNotNull(editorArea.selectedTab).tooltip)
    }

    @Test
    fun `a terminal or sandbox whose shell cannot be started shows an error and opens no tab`(robot: FxRobot) {
        val errors = mutableListOf<String>()
        mainWindow.showError = { _, message -> errors += message }
        val folder = home.resolve("work/project").createDirectories()
        robot.interact { projectService.open(folder) }
        val shell = home.resolve("no-shell")
        shellEnvironment["SHELL"] = shell.toString()

        robot.interact {
            menu(robot, "Terminal").items.single().fire()
            sandboxItems(robot)[0].fire()
            sandboxItems(robot)[1].fire()
            codeIntelligences.single().intelligence.runInTerminal(folder, "uv sync (project)", "uv sync")
        }

        assertEquals(4, errors.size, errors.toString())
        assertTrue(errors[0].startsWith("The terminal cannot be started. $shell could not be started in $folder ("))
        assertTrue(errors[1].startsWith("Claude Code cannot be started. $shell could not be started in $folder ("))
        assertTrue(
            errors[2].startsWith("The Management Console cannot be started. $shell could not be started in $home ("),
        )
        assertTrue(errors[3].startsWith("The terminal cannot be started. $shell could not be started in $folder ("))
        assertEquals(emptyList(), tabTitles(robot))
        assertEquals(0, terminals.openCount)
    }

    @Test
    fun `Tools - Coloring opens one Coloring tab, and show opens it again once it is closed`(robot: FxRobot) {
        val menus =
            robot
                .lookup(".menu-bar")
                .queryAs(MenuBar::class.java)
                .menus
                .map { it.text }
        assertEquals(listOf("Docker Sandbox", "Tools", "Services", "Games", "Help"), menus.takeLast(5))

        val coloringItem = menu(robot, "Tools").items.single { it.text == "Coloring" }
        robot.interact { coloringItem.fire() }
        robot.interact { coloringItem.fire() }

        assertEquals(listOf("Coloring"), tabTitles(robot))
        assertEquals("Color tools", checkNotNull(editorArea.selectedTab).tooltip)

        robot.interact { editorArea.closeAll() }
        assertEquals(emptyList(), tabTitles(robot))
        val red = CssColor.fromRgb8(255, 0, 0)
        robot.interact { colorings.single().show(red) }

        assertEquals(listOf("Coloring"), tabTitles(robot))
        assertEquals("Color tools", checkNotNull(editorArea.selectedTab).tooltip)
    }

    @Test
    fun `Games - each item opens one tab, a second choice selects it, and show opens it again once closed`(
        robot: FxRobot,
    ) {
        assertEquals(
            listOf(
                "Block Breaker",
                "Doubles",
                "Minesweeper",
                "Mini Golf",
                "Orbit Guard",
                "Pipe Puzzle",
                "Solitaire",
                "Sudoku",
                "Word Guess",
            ),
            menu(robot, "Games").items.map { it.text },
        )
        val gameItems = menu(robot, "Games").items
        assertTrue(gameItems.all { it.graphic != null })
        val byText = gameItems.associateBy { it.text }
        val item = byText.getValue("Minesweeper")
        val wordGuessItem = byText.getValue("Word Guess")
        val doublesItem = byText.getValue("Doubles")
        val sudokuItem = byText.getValue("Sudoku")
        val solitaireItem = byText.getValue("Solitaire")
        val orbitGuardItem = byText.getValue("Orbit Guard")
        val blockBreakerItem = byText.getValue("Block Breaker")
        val miniGolfItem = byText.getValue("Mini Golf")
        val pipePuzzleItem = byText.getValue("Pipe Puzzle")
        robot.interact { robot.lookup(".tree-view").query<Node>().requestFocus() }

        robot.interact { item.fire() }
        robot.interact { item.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Minesweeper"), tabTitles(robot))
        assertEquals("Play Minesweeper while you wait", checkNotNull(editorArea.selectedTab).tooltip)
        // The game's board sits in a scroll pane that adds it to the scene a pulse later; the keys belong to it then.
        eventually(robot) { assertTrue(focusIsInSelectedTab()) }

        robot.interact { editorArea.closeAll() }
        assertEquals(emptyList(), tabTitles(robot))
        robot.interact { minesweepers.single().showTab() }

        assertEquals(listOf("Minesweeper"), tabTitles(robot))
        assertEquals("Play Minesweeper while you wait", checkNotNull(editorArea.selectedTab).tooltip)

        robot.interact { wordGuessItem.fire() }
        robot.interact { wordGuessItem.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Minesweeper", "Word Guess"), tabTitles(robot))
        assertEquals("Word Guess", checkNotNull(editorArea.selectedTab).title.value)
        eventually(robot) { assertTrue(focusIsInSelectedTab()) }

        robot.interact { editorArea.closeAll() }
        robot.interact { wordGuesses.single().showTab() }

        assertEquals(listOf("Word Guess"), tabTitles(robot))

        robot.interact { doublesItem.fire() }
        robot.interact { doublesItem.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Word Guess", "Doubles"), tabTitles(robot))
        assertEquals("Doubles", checkNotNull(editorArea.selectedTab).title.value)

        robot.interact { editorArea.closeAll() }
        robot.interact { doublesGames.single().showTab() }

        assertEquals(listOf("Doubles"), tabTitles(robot))

        robot.interact { sudokuItem.fire() }
        robot.interact { sudokuItem.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Doubles", "Sudoku"), tabTitles(robot))
        assertEquals("Sudoku", checkNotNull(editorArea.selectedTab).title.value)

        robot.interact { editorArea.closeAll() }
        robot.interact { sudokuGames.single().showTab() }

        assertEquals(listOf("Sudoku"), tabTitles(robot))

        robot.interact { solitaireItem.fire() }
        robot.interact { solitaireItem.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Sudoku", "Solitaire"), tabTitles(robot))
        assertEquals("Solitaire", checkNotNull(editorArea.selectedTab).title.value)

        robot.interact { editorArea.closeAll() }
        robot.interact { solitaireGames.single().showTab() }

        assertEquals(listOf("Solitaire"), tabTitles(robot))

        robot.interact { orbitGuardItem.fire() }
        robot.interact { orbitGuardItem.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Solitaire", "Orbit Guard"), tabTitles(robot))
        assertEquals("Orbit Guard", checkNotNull(editorArea.selectedTab).title.value)

        robot.interact { editorArea.closeAll() }
        robot.interact { orbitGuardGames.single().showTab() }

        assertEquals(listOf("Orbit Guard"), tabTitles(robot))

        robot.interact { blockBreakerItem.fire() }
        robot.interact { blockBreakerItem.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Orbit Guard", "Block Breaker"), tabTitles(robot))
        assertEquals("Block Breaker", checkNotNull(editorArea.selectedTab).title.value)

        robot.interact { editorArea.closeAll() }
        robot.interact { blockBreakerGames.single().showTab() }

        assertEquals(listOf("Block Breaker"), tabTitles(robot))

        robot.interact { miniGolfItem.fire() }
        robot.interact { miniGolfItem.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Block Breaker", "Mini Golf"), tabTitles(robot))
        assertEquals("Mini Golf", checkNotNull(editorArea.selectedTab).title.value)

        robot.interact { editorArea.closeAll() }
        robot.interact { miniGolfGames.single().showTab() }

        assertEquals(listOf("Mini Golf"), tabTitles(robot))

        robot.interact { pipePuzzleItem.fire() }
        robot.interact { pipePuzzleItem.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Mini Golf", "Pipe Puzzle"), tabTitles(robot))
        assertEquals("Pipe Puzzle", checkNotNull(editorArea.selectedTab).title.value)

        robot.interact { editorArea.closeAll() }
        robot.interact { pipePuzzleGames.single().showTab() }

        assertEquals(listOf("Pipe Puzzle"), tabTitles(robot))
    }

    private fun focusIsInSelectedTab(): Boolean {
        val content = checkNotNull(editorArea.selectedTab).content
        return generateSequence(editorArea.scene?.focusOwner) { it.parent }.any { it === content }
    }

    @Test
    fun `Services - Docker and Databases open one tab each on Alt+8 and Alt+7, and a second choice selects it`(
        robot: FxRobot,
    ) {
        val (databases, docker) = menu(robot, "Services").items
        assertEquals(listOf("Databases", "Docker"), menu(robot, "Services").items.map { it.text })
        assertEquals(KeyCode.DIGIT8, (docker.accelerator as KeyCodeCombination).code)
        val databasesKey = databases.accelerator as KeyCodeCombination
        assertEquals(KeyCode.DIGIT7, databasesKey.code)
        assertEquals(
            if (isMac) KeyCombination.ModifierValue.DOWN else KeyCombination.ModifierValue.UP,
            databasesKey.shortcut,
        )
        assertEquals(
            if (isMac) KeyCombination.ModifierValue.UP else KeyCombination.ModifierValue.DOWN,
            databasesKey.alt,
        )

        robot.interact { docker.fire() }
        robot.interact { editorArea.open(project.resolve("notes.txt").apply { writeText("x") }) }
        robot.interact { docker.fire() }

        assertEquals(listOf("Docker", "notes.txt"), tabTitles(robot))
        assertEquals("Containers, images, volumes and networks", checkNotNull(editorArea.selectedTab).tooltip)

        robot.interact { databases.fire() }
        robot.interact { editorArea.select(editorArea.tabs.first()) }
        robot.interact { this.databases.single().showTab() }

        assertEquals(listOf("Docker", "notes.txt", "Databases"), tabTitles(robot))
        assertEquals("Database connections, consoles and object trees", checkNotNull(editorArea.selectedTab).tooltip)

        // Its own tabs open in the editor area.
        robot.interact {
            this.databases.single().openTab(
                object : EditorTab {
                    override val title = SimpleStringProperty("Results")
                    override val tooltip = "Results"
                    override val content = Label()
                },
            )
        }
        assertEquals(listOf("Docker", "notes.txt", "Databases", "Results"), tabTitles(robot))
    }

    @Test
    fun `clicking the color swatch in the gutter of a style file opens the Coloring tab`(robot: FxRobot) {
        val file = project.resolve("main.css").apply { writeText("a { color: #ff0000; }\n") }
        robot.interact { editorArea.open(file) }
        eventually(robot) { assertEquals(1, robot.lookup(".color-gutter-swatch").queryAllAs(Node::class.java).size) }
        assertEquals(listOf("main.css"), tabTitles(robot))

        val swatch = robot.lookup(".color-gutter-swatch").queryAs(Node::class.java)
        robot.interact {
            Event.fireEvent(
                swatch,
                MouseEvent(
                    MouseEvent.MOUSE_CLICKED,
                    1.0,
                    1.0,
                    1.0,
                    1.0,
                    MouseButton.PRIMARY,
                    1,
                    false,
                    false,
                    false,
                    false,
                    true,
                    false,
                    false,
                    false,
                    false,
                    true,
                    null,
                ),
            )
        }

        assertEquals(listOf("main.css", "Coloring"), tabTitles(robot))
        assertEquals("Color tools", checkNotNull(editorArea.selectedTab).tooltip)
    }

    @Test
    fun `Tools - Codecs, Converting, Translate and Barcodes open tabs, Converting shows its tab for text`(
        robot: FxRobot,
    ) {
        val tools = menu(robot, "Tools").items
        assertEquals(
            listOf("Coloring", "Codecs", "Converting", "Read Aloud", "Translate", "Barcodes"),
            tools.map { it.text },
        )
        val codecsItem = tools.single { it.text == "Codecs" }
        robot.interact { codecsItem.fire() }
        robot.interact { codecsItem.fire() }

        assertEquals(listOf("Codecs"), tabTitles(robot))
        assertEquals("Encode and decode text", checkNotNull(editorArea.selectedTab).tooltip)

        val convertingItem = tools.single { it.text == "Converting" }
        robot.interact { convertingItem.fire() }
        robot.interact { convertingItem.fire() }
        assertEquals(listOf("Codecs", "Converting"), tabTitles(robot))
        assertEquals("Convert between data formats", checkNotNull(editorArea.selectedTab).tooltip)

        val translateItem = tools.single { it.text == "Translate" }
        robot.interact { translateItem.fire() }
        robot.interact { translateItem.fire() }
        assertEquals(listOf("Codecs", "Converting", "Translate 1", "Translate 2"), tabTitles(robot))

        val barcodesItem = tools.last()
        assertEquals("Barcodes", barcodesItem.text)
        robot.interact { barcodesItem.fire() }
        robot.interact { barcodesItem.fire() }
        assertEquals(listOf("Codecs", "Converting", "Translate 1", "Translate 2", "Barcodes"), tabTitles(robot))
        assertEquals("Make and read barcodes and QR codes", checkNotNull(editorArea.selectedTab).tooltip)

        robot.interact { editorArea.closeAll() }
        robot.interact { convertings.single().open("{}", "json") }
        assertEquals(listOf("Converting"), tabTitles(robot))
    }

    @Test
    fun `Barcodes open selects the Barcodes tab, and its Open in Browser button opens the window's web page`(
        robot: FxRobot,
    ) {
        val opened = mutableListOf<URI>()
        mainWindow.openWebPage = { opened += it }
        robot.interact { barcodes.single().open("https://example.com") }
        assertEquals("Barcodes", checkNotNull(editorArea.selectedTab).title.value)
        assertEquals("https://example.com", barcodesText())

        val button =
            WaitForAsyncUtils
                .asyncFx(Callable { checkNotNull(editorArea.selectedTab).content.lookup("#barcodes-open-browser") })
                .get() as Button
        robot.interact { button.fire() }
        assertEquals(listOf(URI("https://example.com")), opened)
    }

    private fun barcodesText(): String =
        WaitForAsyncUtils
            .asyncFx(
                Callable { (checkNotNull(editorArea.selectedTab).content.lookup("#barcodes-text") as TextArea).text },
            ).get()

    @Test
    fun `Open Selection in Codecs in a code editor's context menu opens the Codecs tab with the selection`(
        robot: FxRobot,
    ) {
        val file = project.resolve("notes.txt").apply { writeText("aGVsbG8gd29ybGQ=\n") }
        robot.interact { editorArea.open(file) }
        eventually(robot) { assertEquals(1, robot.lookup(".code-area").queryAllAs(CodeArea::class.java).size) }
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)

        val item =
            WaitForAsyncUtils
                .asyncFx<MenuItem> {
                    area.selectRange(0, 16)
                    val menu = checkNotNull(area.contextMenu)
                    val at = area.localToScreen(5.0, 5.0)
                    menu.show(area, at.x, at.y)
                    menu.items.single { it.text == "Open Selection in Codecs" }.also { menu.hide() }
                }.get()
        assertFalse(item.isDisable)
        robot.interact { item.fire() }

        assertEquals(listOf("notes.txt", "Codecs"), tabTitles(robot))
        val text = robot.lookup(".text-area").queryAllAs(TextArea::class.java).first { it.promptText == "Text" }
        assertEquals("hello world", WaitForAsyncUtils.asyncFx<String> { text.text }.get())
    }

    @Test
    fun `Show Selection as Barcode in a code editor's context menu opens the Barcodes tab with the selection`(
        robot: FxRobot,
    ) {
        val file = project.resolve("notes.txt").apply { writeText("https://example.com/x\n") }
        robot.interact { editorArea.open(file) }
        eventually(robot) { assertEquals(1, robot.lookup(".code-area").queryAllAs(CodeArea::class.java).size) }
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)

        val items =
            WaitForAsyncUtils
                .asyncFx<List<MenuItem>> {
                    area.selectRange(0, 19)
                    val menu = checkNotNull(area.contextMenu)
                    val at = area.localToScreen(5.0, 5.0)
                    menu.show(area, at.x, at.y)
                    menu.items.toList().also { menu.hide() }
                }.get()
        val texts = items.map { it.text }
        assertTrue(
            texts.indexOf("Translate Selection") in 0 until texts.indexOf("Show Selection as Barcode"),
            "items: $texts",
        )
        val item = items.single { it.text == "Show Selection as Barcode" }
        assertFalse(item.isDisable)
        robot.interact { item.fire() }

        assertEquals(listOf("notes.txt", "Barcodes"), tabTitles(robot))
        assertEquals("Barcodes", checkNotNull(editorArea.selectedTab).title.value)
        assertEquals("https://example.com", barcodesText())
    }

    @Test
    fun `Open Selection in Converting follows Codecs' item in a code editor's context menu and opens the tab`(
        robot: FxRobot,
    ) {
        val file = project.resolve("data.json").apply { writeText("{\"a\": 1}\n") }
        robot.interact { editorArea.open(file) }
        eventually(robot) { assertEquals(1, robot.lookup(".code-area").queryAllAs(CodeArea::class.java).size) }
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)

        val items =
            WaitForAsyncUtils
                .asyncFx<List<MenuItem>> {
                    area.selectRange(0, 3)
                    val menu = checkNotNull(area.contextMenu)
                    val at = area.localToScreen(5.0, 5.0)
                    menu.show(area, at.x, at.y)
                    menu.items.toList().also { menu.hide() }
                }.get()
        val texts = items.map { it.text }
        assertTrue(
            texts.indexOf("Open Selection in Codecs") in 0 until texts.indexOf("Open Selection in Converting"),
            "items: $texts",
        )
        robot.interact { items.single { it.text == "Open Selection in Converting" }.fire() }

        assertEquals(listOf("data.json", "Converting"), tabTitles(robot))
    }

    @Test
    fun `Open in Converting without a selection is in the context menu of a code editor`(robot: FxRobot) {
        val file = project.resolve("data.json").apply { writeText("{\"a\": 1}\n") }
        robot.interact { editorArea.open(file) }
        eventually(robot) { assertEquals(1, robot.lookup(".code-area").queryAllAs(CodeArea::class.java).size) }
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)

        val item =
            WaitForAsyncUtils
                .asyncFx<MenuItem> {
                    area.deselect()
                    val menu = checkNotNull(area.contextMenu)
                    val at = area.localToScreen(5.0, 5.0)
                    menu.show(area, at.x, at.y)
                    menu.items.single { it.text == "Open in Converting" }.also { menu.hide() }
                }.get()
        robot.interact { item.fire() }

        assertEquals(listOf("data.json", "Converting"), tabTitles(robot))
    }

    private fun readAloudText(robot: FxRobot): String {
        val area = robot.lookup(".speech-view .code-area").queryAs(CodeArea::class.java)
        return WaitForAsyncUtils.asyncFx<String> { area.text }.get()
    }

    private fun readAloudItem(
        area: CodeArea,
        selection: IntRange?,
    ): MenuItem =
        WaitForAsyncUtils
            .asyncFx<MenuItem> {
                if (selection == null) area.deselect() else area.selectRange(selection.first, selection.last + 1)
                val menu = checkNotNull(area.contextMenu)
                val at = area.localToScreen(5.0, 5.0)
                menu.show(area, at.x, at.y)
                menu.items.single { it.text?.endsWith("Aloud") == true }.also { menu.hide() }
            }.get()

    @Test
    fun `Read Aloud's editor extension is added after the contributed ones`() {
        // The toolbar items of a Markdown view sit in the order the extensions were added (ADR 0206); a Markdown view
        // itself is not in this fixture's viewers, so the order of the window's extensions is what is pinned.
        val extensions = checkNotNull(editorArea.windowServices.get(CodeEditorExtensions::class.java)).extensions
        val contributed = codeIntelligences.single().contributedExtensions
        val readAloud = extensions.indexOf(readAlouds.single().editorExtension)

        assertTrue(contributed.size >= 2, "the fixture's contributions add extensions")
        assertTrue(readAloud >= 0, "Read Aloud extends the editors")
        assertTrue(contributed.all { extensions.indexOf(it) in 0 until readAloud }, "Read Aloud is last")
    }

    @Test
    fun `Tools - Read Aloud opens its tab once`(robot: FxRobot) {
        val item = menu(robot, "Tools").items.single { it.text == "Read Aloud" }
        robot.interact { item.fire() }
        robot.interact { item.fire() }

        assertEquals(listOf("Read Aloud"), tabTitles(robot))
        assertEquals("Read text aloud", checkNotNull(editorArea.selectedTab).tooltip)
    }

    @Test
    fun `Read Selection Aloud in a plain-text editor reads in place, without the Read Aloud tab`(robot: FxRobot) {
        // Plain-text and Markdown editors read in place (ADR 0128); code editors send the text to the tab
        // (ReadAloudExtensionTest). This fixture opens every file as plain text.
        val file = project.resolve("notes.txt").apply { writeText("hello world\nmore\n") }
        robot.interact { editorArea.open(file) }
        eventually(robot) { assertEquals(1, robot.lookup(".code-area").queryAllAs(CodeArea::class.java).size) }
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)

        val item = readAloudItem(area, 0..4)
        assertEquals("Read Selection Aloud", item.text)
        robot.interact { item.fire() }

        assertEquals(listOf("notes.txt"), tabTitles(robot))
        assertEquals(1, robot.lookup("#speech-play").queryAll<Node>().size)
        // The reading started in the editor: its status left idle (preparing, or the setup it lacks here).
        eventually(robot) {
            assertTrue(
                robot
                    .lookup("#speech-status")
                    .queryAs(Label::class.java)
                    .text
                    .isNotEmpty(),
            )
        }
    }

    @Test
    fun `the explorer's Read Aloud asks about unsaved edits and reads the saved file or the saved edits`(
        robot: FxRobot,
    ) {
        val file = project.resolve("notes.txt").apply { writeText("saved text") }
        robot.interact { editorArea.open(file) }
        eventually(robot) { assertEquals(file, editorArea.selectedPath) }
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)
        robot.interact { area.appendText(" edited") }
        val action = fileExplorer.fileActions.single { it.label == "Read Aloud" }
        val asked = mutableListOf<Path>()
        var answer = UnsavedChoice.CANCEL
        mainWindow.askUnsavedChoice = { _, _, f ->
            asked.add(f)
            answer
        }

        robot.interact { action.perform(file) }
        assertEquals(listOf(file), asked)

        answer = UnsavedChoice.USE_SAVED
        robot.interact { action.perform(file) }
        eventually(robot) { assertEquals("saved text", readAloudText(robot)) }
        assertEquals("saved text", file.readText())

        answer = UnsavedChoice.SAVE_AND_USE
        robot.interact { action.perform(file) }
        eventually(robot) { assertEquals("saved text edited", readAloudText(robot)) }
        assertEquals("saved text edited", file.readText())
    }

    private fun translateInput(robot: FxRobot): String =
        WaitForAsyncUtils
            .asyncFx<String> {
                robot
                    .lookup(".translate-view .code-area")
                    .queryAllAs(CodeArea::class.java)
                    .first()
                    .text
            }.get()

    @Test
    fun `Translate Selection opens a numbered Translate tab with the selection`(robot: FxRobot) {
        val file = project.resolve("notes.txt").apply { writeText("hello world\nmore\n") }
        robot.interact { editorArea.open(file) }
        eventually(robot) { assertEquals(1, robot.lookup(".code-area").queryAllAs(CodeArea::class.java).size) }

        val item =
            WaitForAsyncUtils
                .asyncFx<MenuItem> {
                    val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)
                    area.selectRange(0, 5)
                    val menu = checkNotNull(area.contextMenu)
                    val at = area.localToScreen(5.0, 5.0)
                    menu.show(area, at.x, at.y)
                    menu.items.single { it.text == "Translate Selection" }.also { menu.hide() }
                }.get()
        robot.interact { item.fire() }

        assertEquals(listOf("notes.txt", "Translate 1"), tabTitles(robot))
        eventually(robot) { assertEquals("hello", translateInput(robot)) }
    }

    @Test
    fun `the explorer's Translate asks about unsaved edits and translates the saved file`(robot: FxRobot) {
        val file = project.resolve("notes.md").apply { writeText("saved text") }
        robot.interact { editorArea.open(file) }
        eventually(robot) { assertEquals(file, editorArea.selectedPath) }
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)
        robot.interact { area.appendText(" edited") }
        val action = fileExplorer.fileActions.single { it.label == "Translate" }
        val asked = mutableListOf<String>()
        mainWindow.askUnsavedChoice = { _, labels, _ ->
            asked.add(labels.action)
            UnsavedChoice.USE_SAVED
        }

        robot.interact { action.perform(file) }

        assertEquals(listOf("Translate"), asked)
        eventually(robot) { assertEquals("saved text", translateInput(robot)) }
        assertEquals("saved text", file.readText())
    }
}
