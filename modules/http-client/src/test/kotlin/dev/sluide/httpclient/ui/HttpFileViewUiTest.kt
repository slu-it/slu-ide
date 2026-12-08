package dev.sluide.httpclient.ui

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.TestHighlighters
import dev.sluide.editors.core.WindowServices
import dev.sluide.httpclient.HttpClientSession
import dev.sluide.httpclient.HttpFileViewer
import dev.sluide.httpclient.auth.TokenEndpoint
import dev.sluide.httpclient.curl.PrivateValuesAnswer
import dev.sluide.httpclient.curl.privateValuesQuestion
import dev.sluide.httpclient.send.TestServer
import javafx.event.Event
import javafx.event.EventType
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import javafx.scene.control.TextField
import javafx.scene.control.ToggleButton
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import javafx.scene.input.KeyCode
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** `.http` files in their view. Needs a display, see the `uiTest` Gradle task. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class HttpFileViewUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()
    private val viewer = HttpFileViewer(TestHighlighters.registry)
    private val server = TestServer()

    /** The log lines of the background tasks of the requests. */
    private val taskLines = CopyOnWriteArrayList<String>()
    private val session = HttpClientSession(BackgroundTasks.forTests { taskLines += it })

    @AfterEach
    fun stop() {
        session.close()
        server.close()
    }

    /** A host of a window with [session]. */
    private val host =
        object : FileViewHost {
            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            private val services = WindowServices().apply { register(HttpClientSession::class.java, session) }

            override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
        }

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 700.0, 400.0)
        stage.show()
    }

    private fun open(
        file: Path,
        robot: FxRobot,
    ): HttpFileView {
        val view = WaitForAsyncUtils.asyncFx<HttpFileView> { viewer.open(file) as HttpFileView }.get()
        robot.interact { container.children.setAll(view.node) }
        return view
    }

    private fun FxRobot.area() = lookup(".code-area").queryAs(CodeArea::class.java)

    /** Opens [text] as `api.http` in a view of a window with the [session]. */
    private fun openHosted(
        text: String,
        robot: FxRobot,
    ): HttpFileView =
        open(dir.resolve("api.http").apply { writeText(text) }, robot).also { robot.interact { it.host = host } }

    /** Waits until the response's status is not [running][ResponsePane.running] (and not empty) any more. */
    private fun awaitResult(view: HttpFileView): String {
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS) {
            view.response.status.text
                .let { it.isNotEmpty() && it != "Running…" }
        }
        WaitForAsyncUtils.waitForFxEvents()
        return view.response.status.text
    }

    private fun twoRequests() =
        """
        |### First
        |GET ${server.base}/echo?n=1
        |
        |### Second
        |POST ${server.base}/echo?n=2
        |Authorization: Bearer secret
        |
        |hello
        |
        """.trimMargin()

    @Test
    fun `a view asked for the focus before it is shown focuses its text once it is`(robot: FxRobot) {
        val other = TextField()
        robot.interact {
            container.children.setAll(other)
            other.requestFocus()
        }
        val file = dir.resolve("api.http").apply { writeText("GET http://x\n") }
        val view = WaitForAsyncUtils.asyncFx<HttpFileView> { viewer.open(file) as HttpFileView }.get()

        // The text is in a split pane, which adds it to the scene only when it is skinned.
        robot.interact {
            view.focus()
            container.children.setAll(view.node)
        }

        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS) {
            WaitForAsyncUtils.asyncFx<Boolean> { container.scene.focusOwner === robot.area() }.get()
        }
        assertEquals(0, WaitForAsyncUtils.asyncFx<Int> { robot.area().caretPosition }.get())
    }

    @Test
    fun `shows the file highlighted, editable and savable`(robot: FxRobot) {
        val file = dir.resolve("api.http").apply { writeText("### Users\nGET https://example.com/users\n") }
        val view = open(file, robot)
        val area = robot.area()

        assertEquals("### Users\nGET https://example.com/users\n", area.text)
        assertEquals(listOf("comment"), area.getStyleOfChar(1).toList())
        assertEquals(listOf("keyword"), area.getStyleOfChar(11).toList())

        robot.interact { area.insertText(area.length, "Accept: */*\n") }
        assertTrue(view.dirty.get())
        robot.interact { view.save() }
        assertFalse(view.dirty.get())
        assertEquals("### Users\nGET https://example.com/users\nAccept: */*\n", file.readText())
    }

    @Test
    fun `without a window session nothing runs`(robot: FxRobot) {
        val view = open(dir.resolve("api.http").apply { writeText("GET http://x\n") }, robot)

        assertTrue(view.runButton.isDisable)
        assertEquals("Requests run in an IDE window", view.runButton.tooltip.text)
        assertFalse(view.response.node in view.split.items)
    }

    @Test
    fun `a response body is highlighted as its language through the viewer's registry`(robot: FxRobot) {
        val view = openHosted(twoRequests(), robot)
        val status = StatusLine("200 OK", StatusKind.SUCCESS, emptyList())

        robot.interact {
            view.response.show(
                ResponseContent(status, "{\"a\": 1}", null, "json", null, "", "", emptyList()),
            )
        }

        // The highlighting runs in the background; the key `"a"` starts at offset 1.
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            WaitForAsyncUtils
                .asyncFx<Boolean> {
                    val area =
                        view.response.body.node
                            .lookup(".code-area") as CodeArea
                    "property" in area.getStyleOfChar(1)
                }.get()
        }
    }

    @Test
    fun `runs the request at the caret from the toolbar and shows the response`(robot: FxRobot) {
        val view = openHosted(twoRequests(), robot)
        assertFalse(view.runButton.isDisable)

        robot.interact {
            robot.area().moveTo(7, 0)
            view.runButton.fire()
        }

        assertEquals("200 OK", awaitResult(view))
        assertTrue(view.response.node in view.split.items)
        assertTrue("http-status-success" in view.response.status.styleClass)
        assertTrue(
            view.response.body.text
                .startsWith("POST\n"),
            view.response.body.text,
        )
        assertTrue(
            view.response.body.text
                .endsWith("\n\nhello"),
            view.response.body.text,
        )
        assertTrue("authorization: Bearer secret" in view.response.body.text)
        assertTrue(
            view.response.details.text
                .endsWith("${server.base}/echo?n=2"),
            view.response.details.text,
        )
        assertTrue(
            view.response.request.text
                .startsWith("POST ${server.base}/echo?n=2 HTTP/1.1\n"),
        )
        assertTrue("Authorization: Bearer ••••••" in view.response.request.text, view.response.request.text)
        assertTrue("Content-length" in view.response.headers.text || "content-length" in view.response.headers.text)
    }

    @Test
    fun `sends unsaved edits and runs with Shortcut+Enter`(robot: FxRobot) {
        val view = openHosted(twoRequests(), robot)

        robot.interact {
            val area = robot.area()
            area.insertText(2, 0, "X-Unsaved: yes\n")
            area.moveTo(1, 0)
            Event.fireEvent(area, keyPress(KeyCode.ENTER))
        }

        assertEquals("200 OK", awaitResult(view))
        assertTrue(
            view.response.body.text
                .startsWith("GET\n"),
            view.response.body.text,
        )
        assertTrue("x-unsaved: yes" in view.response.body.text, view.response.body.text)
        assertTrue(view.dirty.get())
    }

    @Test
    fun `run icons beside the request lines run their request`(robot: FxRobot) {
        // Long enough that the editor would not shrink to half the view on its own.
        val view = openHosted(twoRequests() + "\n".repeat(60), robot)
        WaitForAsyncUtils.waitForFxEvents()

        val icons = robot.lookup(".http-run-icon").queryAll<Node>().sortedBy { it.localToScene(0.0, 0.0).y }
        assertEquals(2, icons.size)
        robot.interact {
            robot.area().moveTo(5, 0)
            Event.fireEvent(icons[1], mouse(icons[1], MouseEvent.MOUSE_PRESSED))
            Event.fireEvent(icons[1], mouse(icons[1], MouseEvent.MOUSE_CLICKED))
        }

        assertEquals("200 OK", awaitResult(view))
        assertTrue(
            view.response.body.text
                .startsWith("POST\n"),
            view.response.body.text,
        )
        assertEquals(5, robot.area().currentParagraph, "the caret stays")
        assertEquals(0.5, view.split.dividerPositions.single(), 0.05, "the response takes half of the view")
    }

    @Test
    fun `run icons follow edits`(robot: FxRobot) {
        openHosted("GET http://x\n", robot)
        WaitForAsyncUtils.waitForFxEvents()
        assertEquals(1, robot.lookup(".http-run-icon").queryAll<Node>().size)

        robot.interact { robot.area().appendText("\n###\nGET http://y\n") }

        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS) { robot.lookup(".http-run-icon").queryAll<Node>().size == 2 }
    }

    @Test
    fun `unresolved variables are errors and nothing is sent`(robot: FxRobot) {
        val view = openHosted("GET ${server.base}/echo/{{missing}}\n", robot)

        robot.interact { view.runButton.fire() }

        assertEquals("Failed", awaitResult(view))
        assertTrue("missing" in view.response.error.text, view.response.error.text)
        assertSame(view.response.error, view.response.bodyTab.content)
        assertTrue("http-status-failure" in view.response.status.styleClass)
    }

    @Test
    fun `a running request can be cancelled`(robot: FxRobot) {
        val reached = CountDownLatch(1)
        server.handle("/slow") {
            reached.countDown()
            server.released.await(30, TimeUnit.SECONDS)
        }
        val view = openHosted("GET ${server.base}/slow\n", robot)

        robot.interact { view.runButton.fire() }
        assertTrue(reached.await(10, TimeUnit.SECONDS))
        assertFalse(view.cancelButton.isDisable)
        robot.interact { view.cancelButton.fire() }

        assertEquals("Cancelled", awaitResult(view))
        assertTrue(view.cancelButton.isDisable)
    }

    @Test
    fun `runs with the environment chosen for the file in the window`(robot: FxRobot) {
        dir.resolve("http-client.env.json").writeText(
            """{"dev": {"host": "${server.base}"}, "local": {"host": "http://127.0.0.1:1"}}""",
        )
        dir.resolve("http-client.private.env.json").writeText("""{"dev": {"token": "private-token"}}""")
        val text = "GET {{host}}/echo\nX-Token: {{token}}\n"
        val view = openHosted(text, robot)

        awaitEnvironments(view, "No environment", "dev", "local")
        assertEquals("No environment", view.environments.value)
        robot.interact { view.environments.value = "dev" }
        assertEquals("dev", session.environment(dir.resolve("api.http")))
        robot.interact { view.runButton.fire() }

        assertEquals("200 OK", awaitResult(view))
        assertTrue("x-token: private-token" in view.response.body.text, view.response.body.text)
        // Another view of the file in the same window starts with the same environment.
        val other = openHosted(text, robot)
        awaitEnvironments(other, "No environment", "dev", "local")
        assertEquals("dev", other.environments.value)
    }

    @Test
    fun `environment files are read again on each run and their problems shown`(robot: FxRobot) {
        val envFile = dir.resolve("http-client.env.json").apply { writeText("""{"dev": {"host": "x"}}""") }
        val view = openHosted("GET ${server.base}/echo\n", robot)
        assertFalse(view.warning.isVisible)

        envFile.writeText("""{"dev": {"host": "x"}, "staging": {"host": "y"}, "${'$'}shared": {}}""")
        robot.interact { view.runButton.fire() }
        awaitResult(view)

        awaitEnvironments(view, "No environment", "dev", "staging")
        assertTrue(view.warning.isVisible)
        assertEquals("\"${'$'}shared\" is not supported and ignored", view.warning.text)

        envFile.writeText("{ not json")
        robot.interact { view.runButton.fire() }
        awaitResult(view)
        awaitEnvironments(view, "No environment")
        assertTrue(view.warning.text.startsWith("http-client.env.json: "), view.warning.text)
    }

    @Test
    fun `warns when git could commit the private environment file`(robot: FxRobot) {
        val private = dir.resolve("http-client.private.env.json").apply { writeText("""{"dev": {"secret": "s"}}""") }
        val asked = mutableListOf<Path>()
        session.wouldCommit = { file ->
            asked.add(file)
            true
        }

        val view = openHosted("GET ${server.base}/echo\n", robot)

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.warning.isVisible }
        assertEquals(
            "http-client.private.env.json is not ignored by git: its secrets could be committed",
            view.warning.text,
        )
        assertEquals(private, asked.last())

        // A change of the git status is enough, e.g. after adding the file to .gitignore.
        session.wouldCommit = { false }
        robot.interact { session.gitStatusChanged() }
        assertFalse(view.warning.isVisible)
    }

    @Test
    fun `acquires and clears tokens of the chosen environment`(robot: FxRobot) {
        TokenEndpoint().use { endpoint ->
            dir.resolve("http-client.env.json").writeText(
                """
                {"dev": {"Security": {"Auth": {"api": {
                  "Type": "OAuth2", "Grant Type": "Client Credentials", "Token URL": "${endpoint.url}",
                  "Client ID": "c", "Client Secret": "s", "Acquire Automatically": false
                }}}}}
                """.trimIndent(),
            )
            val view =
                openHosted("GET ${server.base}/echo\nAuthorization: Bearer {{${'$'}auth.token(\"api\")}}\n", robot)
            awaitEnvironments(view, "No environment", "dev")

            robot.interact { view.auth.show() }
            assertEquals(
                listOf("Choose an environment first", "", "Clear All Tokens"),
                view.auth.items.map { it.text.orEmpty() },
            )
            robot.interact {
                view.auth.hide()
                view.environments.value = "dev"
                view.auth.show()
            }
            val api = view.auth.items.first() as Menu
            assertEquals("api", api.text)
            robot.interact {
                view.auth.hide()
                api.items.first { it.text == "Acquire Token" }.fire()
            }
            WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.message.text.startsWith("Token 'api' acquired") }
            assertEquals(1, endpoint.calls)

            robot.interact { view.runButton.fire() }
            assertEquals("200 OK", awaitResult(view))
            assertTrue("authorization: Bearer t1" in view.response.body.text, view.response.body.text)

            robot.interact { api.items.first { it.text == "Clear Token" }.fire() }
            assertEquals("Token 'api' cleared", view.message.text)
            robot.interact { view.runButton.fire() }
            assertEquals("Failed", awaitResult(view))
            assertTrue("Acquire the token for 'api' first" in view.response.error.text, view.response.error.text)
        }
    }

    @Test
    fun `failed token requests are shown`(robot: FxRobot) {
        dir.resolve("http-client.env.json").writeText(
            """{"dev": {"Security": {"Auth": {"api": {"Type": "OAuth2", "Grant Type": "Client Credentials",
              "Token URL": "${server.base}/no-token", "Client ID": "c"}}}}}""",
        )
        val view = openHosted("GET ${server.base}/echo\n", robot)
        awaitEnvironments(view, "No environment", "dev")
        robot.interact {
            view.environments.value = "dev"
            view.auth.show()
        }
        val api = view.auth.items.first() as Menu
        robot.interact {
            view.auth.hide()
            api.items.first { it.text == "Acquire Token" }.fire()
        }

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.message.text.startsWith("Token 'api' not acquired: ") }
        assertTrue("http-message-error" in view.message.styleClass)
    }

    @Test
    fun `clears the cookies of the window`(robot: FxRobot) {
        server.handle("/login") { server.respond(it, 200, "ok", "Set-Cookie" to "session=abc; Path=/") }
        val view = openHosted("GET ${server.base}/login\n\n###\nGET ${server.base}/echo\n", robot)
        robot.interact { view.runButton.fire() }
        awaitResult(view)
        val jar = session.clients.cookies.cookieStore
        assertEquals(listOf("session=abc"), jar.cookies.map { "${it.name}=${it.value}" })

        robot.interact { view.clearCookies.fire() }
        assertTrue(jar.cookies.isEmpty())
        assertEquals("Cookies cleared", view.message.text)
        robot.interact { view.run(3) }
        awaitResult(view)
        assertFalse("cookie:" in view.response.body.text, view.response.body.text)
    }

    @Test
    fun `a narrow view shows warnings in a row of their own`(robot: FxRobot) {
        dir.resolve("http-client.private.env.json").writeText("""{"dev": {}}""")
        session.wouldCommit = { true }
        val view = openHosted("GET ${server.base}/echo\n" + "\n".repeat(80), robot)
        robot.interact {
            container.setMaxSize(420.0, 400.0)
            view.clearCookies.fire()
        }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.warning.isVisible }
        WaitForAsyncUtils.waitForFxEvents()

        assertTrue(view.warning.isVisible)
        assertTrue(
            generateSequence<Node>(view.warning) { it.parent }.none { it === view.toolbar },
            "the warning has a row of its own below the toolbar",
        )
        assertTrue(view.warning.height > 0)

        robot.interact { view.run(0) }
        awaitResult(view)
        WaitForAsyncUtils.waitForFxEvents()
        assertEquals(0.5, view.split.dividerPositions.single(), 0.05)
        assertTrue(view.response.node.boundsInParent.height > 100, "the response gets its half of a long file's view")
    }

    /** Waits until the environment files were read (off the FX thread) and [names] are offered. */
    private fun awaitEnvironments(
        view: HttpFileView,
        vararg names: String,
    ) {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.environments.items == names.toList() }
        WaitForAsyncUtils.waitForFxEvents()
    }

    private fun mouse(
        node: Node,
        type: EventType<MouseEvent>,
    ) = MouseEvent(
        type,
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
    ).copyFor(node, node)

    @Test
    fun `comments lines with #`(robot: FxRobot) {
        val view = open(dir.resolve("api.http").apply { writeText("GET http://x\n") }, robot)

        robot.press(robot.area(), KeyCode.DIGIT7, shortcut = true, shift = true)

        assertEquals("# GET http://x\n", robot.area().text)
        assertTrue(view.dirty.get())
    }

    @Test
    fun `follows the file when it is moved, with its environment`(robot: FxRobot) {
        val old = dir.resolve("api.http")
        val view = openHosted("GET http://x\n", robot)
        session.chooseEnvironment(old, "dev")
        val new = dir.resolve("users.http")
        Files.move(old, new)

        assertTrue(view.moved(new))
        robot.interact {
            robot.area().insertText(0, "# moved\n")
            view.save()
        }

        assertEquals(new, view.file)
        assertEquals("# moved\nGET http://x\n", new.readText())
        assertEquals("dev", session.environment(new))
        assertNull(session.environment(old))
    }

    @Test
    fun `Shortcut+Enter outside the text runs nothing`(robot: FxRobot) {
        val view = openHosted(twoRequests(), robot)

        robot.press(view.runButton, KeyCode.ENTER, shortcut = true)

        assertFalse(view.response.node in view.split.items)
    }

    @Test
    fun `Shortcut+Enter in the field of the find bar runs nothing`(robot: FxRobot) {
        val view = openHosted(twoRequests(), robot)
        robot.press(robot.area(), KeyCode.F, shortcut = true)
        WaitForAsyncUtils.waitForFxEvents()
        val field = robot.lookup(".text-field").queryAllAs(TextField::class.java).single { it.isVisible }

        robot.press(field, KeyCode.ENTER, shortcut = true)

        assertFalse(view.response.node in view.split.items)
    }

    @Test
    fun `switches the body between pretty and raw`(robot: FxRobot) {
        server.handle("/json") { server.respond(it, 200, """{"a":1}""", "Content-Type" to "application/json") }
        val view = openHosted("GET ${server.base}/json\n", robot)
        robot.interact { view.runButton.fire() }
        awaitResult(view)
        val pane = view.response

        assertTrue(
            pane.body.text
                .lines()
                .size > 1,
            pane.body.text,
        )
        assertTrue(pane.pretty.isSelected)
        assertFalse(pane.raw.isDisable)

        robot.interact { pane.raw.fire() }
        assertEquals("""{"a":1}""", pane.body.text)
        robot.interact { pane.raw.fire() }
        assertTrue(pane.raw.isSelected, "one of the two stays selected")
        assertEquals("""{"a":1}""", pane.body.text)

        robot.interact { pane.pretty.fire() }
        assertTrue(
            pane.body.text
                .lines()
                .size > 1,
            pane.body.text,
        )
    }

    @Test
    fun `offers no raw body when it is what is shown`(robot: FxRobot) {
        val view = openHosted("GET ${server.base}/echo\n", robot)
        robot.interact { view.runButton.fire() }
        awaitResult(view)

        assertTrue(view.response.raw.isDisable)
    }

    @Test
    fun `the token menu names the missing auth configurations and clears all tokens`(robot: FxRobot) {
        dir.resolve("http-client.env.json").writeText("""{"dev": {"host": "x"}}""")
        val view = openHosted("GET ${server.base}/echo\n", robot)
        awaitEnvironments(view, "No environment", "dev")
        robot.interact {
            view.environments.value = "dev"
            view.auth.show()
        }

        assertEquals(
            listOf("No Security.Auth in dev", "", "Clear All Tokens"),
            view.auth.items.map { it.text.orEmpty() },
        )
        robot.interact {
            view.auth.items
                .last()
                .fire()
        }
        assertEquals("All tokens cleared", view.message.text)
    }

    @Test
    fun `a run without a request replaces the running one`(robot: FxRobot) {
        val reached = CountDownLatch(1)
        server.handle("/slow") {
            reached.countDown()
            server.released.await(30, TimeUnit.SECONDS)
        }
        val view = openHosted("GET ${server.base}/slow\n\n###\n@v = 1\n", robot)
        robot.interact { view.run(0) }
        assertTrue(reached.await(10, TimeUnit.SECONDS))

        robot.interact { view.run(3) }
        // The replaced request ends as cancelled; its result is handed over right after, and must not be shown.
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { taskLines.any { " cancelled after " in it } }
        WaitForAsyncUtils.waitForFxEvents()
        // A shown result would take two more hops (FX thread, background formatting, FX thread); nothing marks one
        // that was ignored, so this waits a short time after the real signal.
        WaitForAsyncUtils.sleep(200, TimeUnit.MILLISECONDS)
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals("Failed", view.response.status.text)
        assertEquals("There is no request at line 4", view.response.error.text)
        assertTrue(view.cancelButton.isDisable)
    }

    private fun <T> fx(read: () -> T): T = WaitForAsyncUtils.asyncFx<T>(read).get()

    /** The item [text] of the editor's context menu opened with the caret on [line]. */
    private fun menuItem(
        robot: FxRobot,
        line: Int,
        text: String,
    ): MenuItem =
        fx {
            val area = robot.area()
            area.moveTo(line, 0)
            val menu = checkNotNull(area.contextMenu)
            val at = area.localToScreen(5.0, 5.0)
            menu.show(area, at.x, at.y)
            val item = menu.items.single { it.text == text }
            menu.hide()
            item
        }

    private fun clipboard(): String? = fx { Clipboard.getSystemClipboard().string }

    private fun putOnClipboard(text: String) =
        fx { Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putString(text) }) }

    @Test
    fun `Copy as cURL copies the request of the line resolved against the chosen environment`(robot: FxRobot) {
        dir.resolve("http-client.env.json").writeText("""{"dev": {"host": "https://dev.example.com"}}""")
        val view = openHosted("GET https://a\n\n###\nGET {{host}}/users\nX-Id: {{\$random.integer(7, 8)}}\n", robot)
        awaitEnvironments(view, "No environment", "dev")
        robot.interact { view.environments.value = "dev" }
        putOnClipboard("before")

        val copy = menuItem(robot, 3, CurlActions.COPY)
        robot.interact { copy.fire() }

        // The environment files are read in the background.
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { clipboard() != "before" }
        assertEquals("curl https://dev.example.com/users \\\n  -L \\\n  -H 'X-Id: 7'", clipboard())
        assertEquals("Copied as cURL", fx { view.message.text })
    }

    @Test
    fun `Copy as cURL asks before it copies private values`(robot: FxRobot) {
        dir.resolve("http-client.env.json").writeText("""{"dev": {}}""")
        dir.resolve("http-client.private.env.json").writeText("""{"dev": {"token": "s3cret"}}""")
        val view = openHosted("GET https://x\nX-Token: {{token}}\n", robot)
        awaitEnvironments(view, "No environment", "dev")
        robot.interact { view.environments.value = "dev" }
        val copy = menuItem(robot, 0, CurlActions.COPY)

        for ((answer, copied) in listOf(
            PrivateValuesAnswer.CANCEL to null,
            PrivateValuesAnswer.KEEP to "{{token}}",
            PrivateValuesAnswer.INCLUDE to "s3cret",
        )) {
            putOnClipboard("before")
            val asked = CountDownLatch(1)
            var names: List<String> = emptyList()
            robot.interact {
                view.askPrivateValues = { _, it ->
                    names = it
                    asked.countDown()
                    answer
                }
                copy.fire()
            }
            // The question comes after the environment files were read in the background.
            assertTrue(asked.await(10, TimeUnit.SECONDS))
            WaitForAsyncUtils.waitForFxEvents()

            assertEquals(listOf("token"), names)
            val expected = copied?.let { "curl https://x \\\n  -L \\\n  -H 'X-Token: $it'" } ?: "before"
            assertEquals(expected, clipboard(), answer.name)
        }
    }

    @Test
    fun `the private values dialog has Cancel as its default button`() {
        val buttons =
            fx {
                val dialog = privateValuesDialog(null, listOf("token"))
                listOf(ButtonType.CANCEL, INCLUDE_BUTTON, KEEP_BUTTON).map {
                    (dialog.dialogPane.lookupButton(it) as Button).isDefaultButton
                } + (dialog.contentText == privateValuesQuestion(listOf("token")))
            }

        assertEquals(listOf(true, false, false, true), buttons)
    }

    @Test
    fun `Paste cURL as Request inserts the clipboard's command after the request of the line, undoable`(
        robot: FxRobot,
    ) {
        val text = "GET https://a\n\n###\nGET https://b\n"
        openHosted(text, robot)
        putOnClipboard("no curl")
        val disabled = menuItem(robot, 0, CurlActions.PASTE)
        assertTrue(fx { disabled.isDisable })

        putOnClipboard("curl -L https://n -H 'A: b'")
        val paste = menuItem(robot, 0, CurlActions.PASTE)
        assertFalse(fx { paste.isDisable })
        robot.interact { paste.fire() }

        assertEquals("GET https://a\n\n###\nGET https://n\nA: b\n\n###\nGET https://b\n", fx { robot.area().text })
        assertEquals(3, fx { robot.area().currentParagraph })
        robot.interact { robot.area().undo() }
        assertEquals(text, fx { robot.area().text })
    }

    @Test
    fun `Paste cURL as Request shows why a command cannot be pasted`(robot: FxRobot) {
        val view = openHosted("GET https://a\n", robot)
        putOnClipboard("curl --data-raw '< /home/me/.ssh/id_rsa' https://x")

        val paste = menuItem(robot, 0, CurlActions.PASTE)
        robot.interact { paste.fire() }

        assertEquals("GET https://a\n", fx { robot.area().text })
        assertEquals(
            "Could not paste cURL: Line 1 of the body starts with '<', which a .http file reads as a file to include",
            fx { view.message.tooltip.text },
        )
    }

    @Test
    fun `the soft wrap button is first in the toolbar and wraps the editor`(robot: FxRobot) {
        val view = openHosted("GET ${server.base}/echo\n", robot)
        val button =
            fx {
                view.toolbar.leading
                    .first()
                    .lookup(".soft-wrap-toggle")
            }

        assertIs<ToggleButton>(button)
        assertTrue(fx { button.isVisible })
        assertFalse(robot.area().isWrapText)
        robot.interact { button.fire() }
        assertTrue(robot.area().isWrapText)
    }
}
