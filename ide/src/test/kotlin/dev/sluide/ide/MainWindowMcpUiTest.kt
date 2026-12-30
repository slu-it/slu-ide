package dev.sluide.ide

import dev.sluide.dockersandbox.DockerSandbox
import dev.sluide.dockersandbox.SandboxAction
import dev.sluide.editors.area.EditorTab
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.ide.mcp.FxHop
import dev.sluide.ide.mcp.WindowMcp
import dev.sluide.mcp.McpSessionId
import dev.sluide.mcp.ThoreauMcp
import dev.sluide.mcp.tools.THOREAU_MCP_INSTRUCTIONS
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.stage.Stage
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readLines
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

private val mapper = JsonMapper()

/**
 * UI tests of the main window's wiring of Thoreau MCP (ADR 0220): a Docker Sandbox session started from the menu, with
 * a stand-in `sbx` that records what it got, whose tool calls go over HTTP to the window's server. Needs a display.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowMcpUiTest : MainWindowUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    /** What the OS notifications were asked to show. */
    private val notified = mutableListOf<Pair<String, String>>()

    /** What a click on the last OS notification does. */
    private var click: () -> Unit = {}

    private fun recordNotifications() =
        onFx {
            mainWindow.mcp.sendOsNotification = { title, message, onClick ->
                notified += title to message
                click = onClick
            }
        }

    private fun <T> onFx(read: () -> T): T = WaitForAsyncUtils.asyncFx<T> { read() }.get()

    /** A session in a new project, as the menu starts it. */
    private class Session(
        val folder: Path,
        val url: URI,
        val authorization: String,
    )

    private val args: Path get() = home.resolve("args.txt")

    private fun startSession(robot: FxRobot): Session {
        val bin = home.resolve("bin").createDirectories()
        bin.resolve("sbx").apply {
            writeText(
                "#!/bin/sh\n" +
                    "if [ \"\$1\" = policy ]; then echo \"\$@\" >> '${home.resolve("policy.txt")}'; exit 0; fi\n" +
                    "printf '%s\\n' \"\$@\" > '$args.tmp' && mv '$args.tmp' '$args'\n" +
                    "while [ ! -e '${home.resolve("stop")}' ]; do sleep 0.1; done\n",
            )
            toFile().setExecutable(true)
        }
        home.resolve(".profile").writeText("PATH=\"$bin:\$PATH\"\nexport PATH\n")
        shellEnvironment += mapOf("HOME" to home.toString(), "SHELL" to "/bin/sh")
        val folder = home.resolve("work/project").createDirectories()
        folder.resolve("notes.txt").writeText("one\ntwo words\nthree\n")
        folder.resolve("other.txt").writeText("other\n")
        recordNotifications()
        robot.interact { projectService.open(folder) }
        robot.interact { sandboxItems(robot)[0].fire() }
        eventually(robot) { assertTrue(args.exists(), "the session's sbx did not run") }
        val given = args.readLines()
        assertTrue("--mcp-config" in given, "no server for the session: $given")
        val config = mapper.readTree(given[given.indexOf("--mcp-config") + 1])
        val server = config["mcpServers"]["thoreau"]
        val url = URI(server["url"].stringValue().replace("host.docker.internal", "127.0.0.1"))
        return Session(folder, url, server["headers"]["Authorization"].stringValue())
    }

    /** Calls the tool [name] as the session's agent does; from the test thread, as the server hops to the FX thread. */
    private fun call(
        session: Session,
        name: String,
        arguments: Map<String, Any>,
    ): HttpResponse<String> {
        val body =
            mapper.writeValueAsString(
                mapOf(
                    "jsonrpc" to "2.0",
                    "id" to 1,
                    "method" to "tools/call",
                    "params" to
                        mapOf(
                            "name" to name,
                            "arguments" to arguments,
                            "_meta" to mapOf("io.modelcontextprotocol/protocolVersion" to "2026-07-28"),
                        ),
                ),
            )
        val request =
            HttpRequest
                .newBuilder(session.url)
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("Authorization", session.authorization)
                .header("MCP-Protocol-Version", "2026-07-28")
                .header("Mcp-Method", "tools/call")
                .header("Mcp-Name", name)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()
        return HttpClient.newHttpClient().use { it.send(request, HttpResponse.BodyHandlers.ofString()) }
    }

    private fun sessionTab() = onFx { editorArea.tabs.single { it.title.value.startsWith("Docker Sandbox 1") } }

    /** The session's tab on the right, a file on the left, so that "beside the session" means the left side. */
    private fun sessionOnTheRight(
        robot: FxRobot,
        session: Session,
    ) {
        robot.interact { editorArea.open(session.folder.resolve("other.txt")) }
        moveToRight(robot, "Docker Sandbox 1")
        assertEquals(true, onFx { editorArea.isOnRight(sessionTab()) })
    }

    /** The focus on the explorer, outside both sides of the editor area, so that the session's tab alone decides. */
    private fun focusExplorer(robot: FxRobot): javafx.scene.Node {
        eventually(robot) {
            robot.interact { fileExplorer.requestFocus() }
            assertSame(fileExplorer, onFx { stage.scene.focusOwner })
        }
        return fileExplorer
    }

    @Test
    fun `a session opens the port for the sandbox and gets the server as its mcp config`(robot: FxRobot) {
        val session = startSession(robot)

        assertEquals(
            listOf("policy allow network localhost:${session.url.port}"),
            home.resolve("policy.txt").readLines(),
        )
        assertEquals(listOf("run", "claude", ".", "--", "--mcp-config"), args.readLines().take(5))
        assertFalse(session.authorization.removePrefix("Bearer ") in onFx { sessionTab().tooltip })
    }

    @Test
    fun `open_file shows the range on the side away from the session's tab and leaves the focus`(robot: FxRobot) {
        val session = startSession(robot)
        val focused = focusExplorer(robot)
        val file = session.folder.resolve("notes.txt")

        val answer =
            call(
                session,
                "open_file",
                mapOf("path" to "notes.txt", "line" to 2, "column" to 1, "endLine" to 2, "endColumn" to 4),
            )

        assertTrue("Opened notes.txt at line 2" in answer.body(), answer.body())
        assertEquals(true, onFx { editorArea.isOnRight(file) })
        eventually(robot) {
            assertEquals(
                listOf("two"),
                onFx { robot.lookup(".code-area").queryAllAs(CodeArea::class.java).map { it.selectedText } }
                    .filter { it.isNotEmpty() },
            )
        }
        assertSame(focused, onFx { stage.scene.focusOwner })
    }

    @Test
    fun `open_file shows a file left of a session's tab on the right, and says when it cannot show one`(
        robot: FxRobot,
    ) {
        val session = startSession(robot)
        sessionOnTheRight(robot, session)
        focusExplorer(robot)
        val file = session.folder.resolve("notes.txt")
        session.folder.resolve("data.dat").writeBytes(byteArrayOf(0, 1, 2, 0))
        val page = session.folder.resolve("page.prv").apply { writeText("text\n") }

        call(session, "open_file", mapOf("path" to "notes.txt"))
        val refused = call(session, "open_file", mapOf("path" to "data.dat"))
        call(session, "open_file", mapOf("path" to "page.prv"))

        assertEquals(false, onFx { editorArea.isOnRight(file) })
        assertTrue("Thoreau cannot show this file." in refused.body(), refused.body())
        assertEquals(
            PreviewMode.SOURCE,
            onFx { (editorArea.viewOf(page) as PreviewFileView).mode.get() },
            "source only",
        )
    }

    @Test
    fun `create_scratch shows the new scratch beside the session's tab and keeps the explorer's selection`(
        robot: FxRobot,
    ) {
        val session = startSession(robot)
        val focused = focusExplorer(robot)
        val notes = session.folder.resolve("notes.txt")
        eventually(robot) { assertTrue(onFx { fileExplorer.reveal(notes) }) }
        val scratch = scratchFiles.folder.resolve("from-agents/plan.md")

        val answer = call(session, "create_scratch", mapOf("name" to "plan", "extension" to "md", "content" to "# P"))

        assertTrue("Created scratch file plan.md " in answer.body(), answer.body())
        assertEquals(true, onFx { editorArea.isOnRight(scratch) })
        assertEquals(notes, onFx { fileExplorer.selectionModel.selectedItem?.value })
        assertSame(focused, onFx { stage.scene.focusOwner })

        call(session, "create_scratch", mapOf("name" to "page", "extension" to "prv", "content" to "text"))
        val page = scratchFiles.folder.resolve("from-agents/page.prv")
        assertEquals(
            PreviewMode.SOURCE,
            onFx { (editorArea.viewOf(page) as PreviewFileView).mode.get() },
            "source only",
        )

        // An empty one is deleted when its tab closes, also in the agents' folder.
        call(session, "create_scratch", mapOf("name" to "empty", "extension" to "md", "content" to ""))
        val empty = scratchFiles.folder.resolve("from-agents/empty.md")
        assertTrue(empty.exists())
        robot.interact { editorArea.closeUnder(empty, emptyList()) }
        assertFalse(empty.exists())
    }

    private fun bar() = mainWindow.mcp.noticeBar

    private fun barLabel(id: String) = onFx { (bar().lookup("#$id") as Label) }

    private fun barButton(id: String) = onFx { (bar().lookup("#$id") as Button) }

    @Test
    fun `notify marks the session's tab and shows a row with Show and a close button`(robot: FxRobot) {
        val session = startSession(robot)
        // Another tab is shown, so that the session's tab is one the user is not looking at.
        robot.interact { editorArea.open(session.folder.resolve("other.txt")) }
        val notes = onFx { editorArea.selectedTab }
        onFx { mainWindow.mcp.windowFocused = { false } }
        assertFalse(onFx { bar().isVisible || bar().isManaged })

        val answer = call(session, "notify", mapOf("message" to "Tests are green."))

        assertTrue("notified" in answer.body(), answer.body())
        assertEquals(1, onFx { robot.lookup(".tab-attention").queryAll<javafx.scene.Node>().size })
        assertTrue(onFx { bar().isVisible && bar().isManaged })
        assertEquals("Docker Sandbox 1", onFx { barLabel("mcp-notice-title").text })
        WaitForAsyncUtils.waitForFxEvents()
        assertTrue("Bold" in onFx { barLabel("mcp-notice-title").font.style })
        assertTrue(onFx { bar().background != null }, "the row has no colour of its own")
        val show = barButton("mcp-notice-show")
        val close = barButton("mcp-notice-close")
        assertTrue(onFx { show.isVisible && show.isManaged })
        assertFalse(onFx { show.isFocusTraversable || close.isFocusTraversable })
        assertEquals("Dismiss", onFx { close.tooltip.text })
        // A short message leaves the buttons at the right end.
        assertEquals(onFx { bar().width - bar().padding.right }, onFx { close.boundsInParent.maxX }, 1.0)
        assertEquals("Tests are green.", onFx { barLabel("mcp-notice-message").text })
        assertEquals(listOf("Thoreau: Docker Sandbox 1" to "Tests are green."), notified)
        assertSame(notes, onFx { editorArea.selectedTab }, "the session's tab was not selected by the notice")

        robot.interact { barButton("mcp-notice-show").fire() }
        assertSame(sessionTab(), onFx { editorArea.selectedTab })

        robot.interact { barButton("mcp-notice-close").fire() }
        assertFalse(onFx { bar().isVisible || bar().isManaged })

        // Show stays while the session's tab is open, whatever other tabs close.
        val closed = sessionTab()
        call(session, "notify", mapOf("message" to "Tests are green."))
        robot.interact { editorArea.close(checkNotNull(notes)) }
        assertTrue(onFx { show.isVisible && show.isManaged })

        // Its tab closed: nothing left to show, the message stays, also for a later notify that names the tab.
        robot.interact { editorArea.close(closed) }
        assertTrue(onFx { bar().isVisible })
        assertEquals("Tests are green.", onFx { barLabel("mcp-notice-message").text })
        assertFalse(onFx { show.isVisible || show.isManaged }, "Show after the tab closed")
        robot.interact { bar().display(closed, "Docker Sandbox 1", "Late.") }
        assertFalse(onFx { show.isVisible || show.isManaged }, "Show for a closed tab")
    }

    @Test
    fun `a new notify replaces the shown one, without an OS notification in a focused window`(robot: FxRobot) {
        val session = startSession(robot)
        onFx { mainWindow.mcp.windowFocused = { true } }
        // Narrow, so that the message would take far more than three lines. The row, not the stage: TestFX reuses the
        // stage, which would stay narrow for the test classes that follow.
        robot.interact { bar().maxWidth = 400.0 }
        val long = "first\n".repeat(30) + "word ".repeat(50)

        call(session, "notify", mapOf("message" to "old"))
        call(session, "notify", mapOf("message" to long.trim()))

        assertEquals(emptyList(), notified)
        val message = barLabel("mcp-notice-message")
        assertFalse(onFx { '\n' in message.text })
        val tooltip = onFx { message.tooltip }
        assertEquals(long.trim(), onFx { tooltip.text })
        assertTrue(onFx { tooltip.isWrapText && tooltip.maxWidth == 500.0 && tooltip.maxHeight == 600.0 })
        assertThreeLines()
        // The name and the buttons keep their width.
        listOf("mcp-notice-title", "mcp-notice-show", "mcp-notice-close").forEach { id ->
            val node = onFx { bar().lookup("#$id") as javafx.scene.control.Labeled }
            assertTrue(onFx { node.width >= node.prefWidth(-1.0) - 0.5 }, "$id is cut off")
        }

        // The lines are those of the message's font.
        robot.interact { message.style = "-fx-font-size: 30px" }
        assertThreeLines()
    }

    /** Three lines of the message's font are shown, neither fewer nor more, however long the message is. */
    private fun assertThreeLines() {
        WaitForAsyncUtils.waitForFxEvents()
        val message = barLabel("mcp-notice-message")
        val line =
            onFx {
                javafx.scene.text
                    .Text("Ag")
                    .apply { font = message.font }
                    .layoutBounds.height
            }
        val height = onFx { message.height }
        assertTrue(height > 2.5 * line && height < 4 * line, "height $height, line $line")
    }

    @Test
    fun `a notify of a session without a tab shows the row without Show`(robot: FxRobot) {
        recordNotifications()
        onFx { mainWindow.mcp.windowFocused = { false } }

        robot.interact { mainWindow.mcp.notice("hello", McpSessionId("unknown")) }

        assertEquals("Docker Sandbox", onFx { barLabel("mcp-notice-title").text })
        assertFalse(onFx { barButton("mcp-notice-show").let { it.isVisible || it.isManaged } })
        assertEquals(listOf("Thoreau: Docker Sandbox" to "hello"), notified)
    }

    @Test
    fun `a file of a session without a tab opens on the right`(robot: FxRobot) {
        val folder = home.resolve("work/project").createDirectories()
        val file = folder.resolve("a.txt").apply { writeText("a\n") }
        robot.interact { projectService.open(folder) }
        robot.interact { editorArea.open(folder.resolve("b.txt").apply { writeText("b\n") }) }
        focusExplorer(robot)

        robot.interact { mainWindow.mcp.openBeside(file, null, McpSessionId("unknown")) }

        assertEquals(true, onFx { editorArea.isOnRight(file) })
    }

    @Test
    fun `an FX hop refuses to be called on the FX thread, which would wait for itself`(robot: FxRobot) {
        val failure = onFx { runCatching { FxHop(runLater = { it.run() }).call { 1 } }.exceptionOrNull() }

        assertTrue(failure is IllegalStateException, "$failure")
        assertEquals("An FX hop on the FX thread would wait for itself", failure?.message)
    }

    @Test
    fun `a notice of an unfocused window goes out through the notifications it was given`(robot: FxRobot) {
        val asked = mutableListOf<Pair<String, String>>()

        onFx {
            val mcp =
                WindowMcp(
                    thoreauMcps.first(),
                    dockerSandboxes.first(),
                    editorArea,
                    scratchFiles,
                    notify = { title, message, _ -> asked += title to message },
                )
            // Wiring also takes over the fixture window's server and sandboxes, which this test does not use; it is the
            // way to give this second WindowMcp its stage.
            mcp.wire(stage)
            mcp.windowFocused = { false }
            mcp.notice("hello", McpSessionId("unknown"))
        }

        assertEquals(listOf("Thoreau: Docker Sandbox" to "hello"), asked)
    }

    /** A session that notified the unfocused window while the user looked at another tab, which is returned. */
    private fun notifiedSession(robot: FxRobot): EditorTab {
        val session = startSession(robot)
        robot.interact { editorArea.open(session.folder.resolve("other.txt")) }
        val other = onFx { checkNotNull(editorArea.selectedTab) }
        onFx { mainWindow.mcp.windowFocused = { false } }
        call(session, "notify", mapOf("message" to "Done."))
        return other
    }

    /** Clicks, and fails on what the click throws, there or in the work it queues on the FX thread. */
    private fun clickFromAnotherThread() {
        val thrown = CopyOnWriteArrayList<Throwable>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> thrown += error }
        try {
            Thread { click() }.apply { start() }.join()
            WaitForAsyncUtils.waitForFxEvents()
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
        assertEquals(emptyList<Throwable>(), thrown)
    }

    @Test
    fun `a click on the OS notification selects the session's tab, from any thread`(robot: FxRobot) {
        val other = notifiedSession(robot)

        clickFromAnotherThread()

        assertSame(sessionTab(), onFx { editorArea.selectedTab })

        // On the FX thread, as macOS may call it: queued, not run inside the caller.
        robot.interact { editorArea.select(other) }
        onFx {
            click()
            assertSame(other, editorArea.selectedTab)
        }
        WaitForAsyncUtils.waitForFxEvents()
        assertSame(sessionTab(), onFx { editorArea.selectedTab })
    }

    @Test
    fun `a click does nothing once the window closes, also one still queued`(robot: FxRobot) {
        val other = notifiedSession(robot)

        onFx {
            click()
            mainWindow.mcp.close()
        }
        WaitForAsyncUtils.waitForFxEvents()

        assertSame(other, onFx { editorArea.selectedTab })
    }

    @Test
    fun `a click for a session's tab that was closed meanwhile selects nothing`(robot: FxRobot) {
        val other = notifiedSession(robot)
        // Held over the click, which holds it weakly: a collected tab would not reach the check.
        val closed = sessionTab()
        robot.interact { editorArea.close(closed) }
        assertSame(other, onFx { editorArea.selectedTab })

        clickFromAnotherThread()

        assertSame(other, onFx { editorArea.selectedTab })
        assertFalse(onFx { closed in editorArea.tabs })
    }

    @Test
    fun `a click leaves its window de-iconified and focused`(robot: FxRobot) {
        // A window of this test's own: the shared one stays as it is.
        lateinit var mcp: WindowMcp
        lateinit var own: Stage
        lateinit var away: Stage
        onFx {
            own = Stage().apply { show() }
            away = Stage().apply { show() }
            mcp =
                WindowMcp(
                    ThoreauMcp(projectData).also(thoreauMcps::add),
                    DockerSandbox(terminals, home, shellEnvironment, CompletableFuture.completedFuture(false)),
                    editorArea(),
                    scratchFiles,
                    notify = { _, _, onClick -> click = onClick },
                )
            mcp.wire(own)
            mcp.windowFocused = { false }
            mcp.notice("hello", McpSessionId("unknown"))
        }
        try {
            eventually(robot) {
                away.requestFocus()
                assertFalse(own.isFocused)
            }

            clickFromAnotherThread()
            eventually(robot) { assertTrue(own.isFocused, "the window did not get the focus") }

            // The change, not the state after it: without a window manager the toolkit may report the iconify again.
            val changes = mutableListOf<Boolean>()
            robot.interact {
                own.isIconified = true
                own.iconifiedProperty().addListener { _, _, iconified -> changes += iconified }
            }
            clickFromAnotherThread()
            assertTrue(false in onFx { changes.toList() }, "the window stayed iconified")
        } finally {
            robot.interact {
                mcp.close()
                own.close()
                away.close()
            }
        }
    }

    @Test
    fun `the session's end revokes its token`(robot: FxRobot) {
        val session = startSession(robot)
        assertEquals(200, call(session, "notify", mapOf("message" to "alive")).statusCode())

        home.resolve("stop").writeText("")

        eventually(robot) { assertEquals(401, call(session, "notify", mapOf("message" to "gone")).statusCode()) }
    }

    @Test
    fun `the window's sandboxes ask the server for a session's addition, none with Thoreau MCP off`(robot: FxRobot) {
        val folder = home.resolve("work/project").createDirectories()

        val addition =
            onFx {
                dockerSandboxes.first().sessionSetup?.prepare(
                    SandboxAction.CLAUDE_CODE,
                    folder,
                )
            }

        assertTrue(
            addition?.prefix.orEmpty().startsWith("sbx policy allow network localhost:287"),
            "${addition?.prefix}",
        )
        assertEquals(THOREAU_MCP_INSTRUCTIONS, thoreauMcps.first().instructions)
        projectData.update(folder) { it.putObject("mcp").put("enabled", false) }
        val off =
            onFx { runCatching { dockerSandboxes.first().sessionSetup?.prepare(SandboxAction.CLAUDE_CODE, folder) } }
        assertEquals(Result.success(null), off)
    }

    @Test
    fun `work an agent's call has queued is not done in a disposed window`(robot: FxRobot) {
        var ran = false
        robot.interact { mainWindow.dispose() }
        val request = Thread { runCatching { mainWindow.mcp.hop.call { ran = true } } }.apply { start() }
        // Waiting, so the work is queued, or done already; the FX job after it runs when the work has had its turn.
        eventually(robot) { assertTrue(request.state in setOf(Thread.State.TIMED_WAITING, Thread.State.TERMINATED)) }
        WaitForAsyncUtils.waitForFxEvents()

        assertFalse(onFx { ran })
        request.interrupt()
        request.join()
    }

    @Test
    fun `the window's focus is its stage's`(robot: FxRobot) {
        assertFalse(onFx { mainWindow.mcp.windowFocused(Stage()) })
        assertEquals(onFx { stage.isFocused }, onFx { mainWindow.mcp.windowFocused(stage) })
    }
}
