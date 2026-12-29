package dev.sluide.mcp

import dev.sluide.editors.area.EditorTab
import dev.sluide.projectdata.ProjectDataStore
import dev.sluide.testsupport.LogCapture
import javafx.beans.property.SimpleStringProperty
import javafx.beans.value.ObservableValue
import javafx.scene.Node
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private class StubTab : EditorTab {
    override val title: ObservableValue<String> = SimpleStringProperty("Terminal")
    override val tooltip = ""
    override val content: Node get() = error("never shown")
}

private fun listen(port: Int) = ServerSocket(port, 1, InetAddress.getByName("127.0.0.1"))

/** A range of [size] ports below the ephemeral ports that are all free right now. */
private fun freeRange(size: Int): IntRange {
    repeat(100) {
        val first = (20_000..27_000).random()
        val range = first until first + size
        try {
            range.map(::listen).forEach { it.close() }
            return range
        } catch (_: IOException) {
            // Try another one.
        }
    }
    error("no free port range")
}

class ThoreauMcpTest {
    @TempDir
    lateinit var dir: Path

    private val range = freeRange(3)
    private val project: Path by lazy { dir.resolve("app") }
    private val store by lazy {
        ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList())
    }
    private val settings by lazy { McpProjectSettings(store) }
    private val opened = mutableListOf<AutoCloseable>()
    private val mcp by lazy { ThoreauMcp(store, range).also(opened::add) }

    @AfterEach
    fun tearDown() {
        opened.forEach { it.close() }
    }

    private fun occupy(port: Int) = listen(port).also(opened::add)

    private fun prepare() = assertNotNull(mcp.prepareSession(project))

    private fun token(grant: McpSessionGrant): String =
        json(grant.configJson)
            .path("mcpServers")
            .path("thoreau")
            .path("headers")
            .path("Authorization")
            .asString()
            .removePrefix("Bearer ")

    private fun listTools(grant: McpSessionGrant) =
        McpHttp { grant.port }.post(token(grant), "tools/list", requestBody("tools/list"))

    @Test
    fun `the first session binds the server, picks the port and stores it`() {
        assertEquals("Port picked automatically · starts with the first Docker Sandbox session", mcp.status.value)

        val grant =
            LogCapture(ThoreauMcp::class.java.name).use { log ->
                prepare().also { assertEquals(emptyList(), log.lines.toList()) }
            }

        assertEquals(range.first, grant.port)
        assertEquals(range.first, settings.read(project).port)
        assertEquals(200, listTools(grant).status)
    }

    @Test
    fun `the config has the URL and the session's token`() {
        val grant = prepare()

        val token = token(grant)

        assertEquals(43, token.length)
        assertEquals(
            json(
                """{"mcpServers":{"thoreau":{"type":"http","url":"http://host.docker.internal:${grant.port}/mcp",""" +
                    """"headers":{"Authorization":"Bearer $token"}}}}""",
            ),
            json(grant.configJson),
        )
    }

    @Test
    fun `the second session reuses the server with a token of its own`() {
        val first = prepare()
        val second = prepare()

        assertEquals(first.port, second.port)
        assertNotEquals(first.session, second.session)
        assertNotEquals(token(first), token(second))
        assertEquals(200, listTools(first).status)
        assertEquals(200, listTools(second).status)
        assertEquals("Running on 127.0.0.1:${first.port} · 2 sessions", mcp.status.value)
    }

    @Test
    fun `tools and instructions set on the bean are served`() {
        mcp.instructions = "Use them."
        val grant = prepare()
        mcp.tools = listOf(FakeTool("late_tool"))

        val discover =
            McpHttp { grant.port }.post(token(grant), "server/discover", requestBody("server/discover"))

        assertEquals("Use them.", json(discover.body).path("result").path("instructions").asString())
        assertTrue("late_tool" in listTools(grant).body)
    }

    @Test
    fun `an occupied stored port gives the next one, which is stored and reported`() {
        settings.write(project, McpSettings(range.first))
        occupy(range.first)

        val grant =
            LogCapture(ThoreauMcp::class.java.name).use { log ->
                prepare().also {
                    val line = log.lines.single().second
                    assertTrue("Cannot bind the Thoreau MCP port ${range.first}" in line, line)
                    assertTrue("in use" in line, line)
                }
            }

        assertEquals(range.first + 1, grant.port)
        assertEquals(range.first + 1, settings.read(project).port)
        assertEquals("Port ${range.first} was in use; now ${range.first + 1}", mcp.status.value)
        assertEquals(200, listTools(grant).status)
        mcp.end(grant.session)
        assertEquals("Running on 127.0.0.1:${range.first + 1} · 0 sessions", mcp.status.value)
    }

    @Test
    fun `the next session clears the notice of a re-pick`() {
        settings.write(project, McpSettings(range.first))
        occupy(range.first)
        prepare()

        prepare()

        assertEquals("Running on 127.0.0.1:${range.first + 1} · 2 sessions", mcp.status.value)
    }

    @Test
    fun `applied settings clear the notice of a full range`() {
        range.forEach(::occupy)
        assertNull(mcp.prepareSession(project))
        settings.write(project, McpSettings(enabled = false))

        mcp.settingsChanged(project)

        assertEquals("Off", mcp.status.value)
    }

    @Test
    fun `instructions of more than 4096 characters are refused when set, not at a session start`() {
        mcp.instructions = "x".repeat(4096)

        assertFailsWith<IllegalArgumentException> { mcp.instructions = "x".repeat(4097) }

        assertEquals("x".repeat(4096), mcp.instructions)
        assertEquals(200, listTools(prepare()).status)
    }

    @Test
    fun `a stored port outside the range is used`() {
        val other = freeRange(1).first
        settings.write(project, McpSettings(other))

        assertEquals(other, prepare().port)
        assertEquals("Running on 127.0.0.1:$other · 1 session", mcp.status.value)
    }

    @Test
    fun `a port another project stores is skipped`() {
        settings.write(dir.resolve("other"), McpSettings(range.first))

        assertEquals(range.first + 1, prepare().port)
    }

    @Test
    fun `an unbindable port is skipped when picking`() {
        occupy(range.first)

        LogCapture(ThoreauMcp::class.java.name).use { log ->
            assertEquals(range.first + 1, prepare().port)
            // Not even tried as a server's port.
            assertEquals(emptyList(), log.lines.toList())
        }
        assertEquals("Running on 127.0.0.1:${range.first + 1} · 1 session", mcp.status.value)
    }

    @Test
    fun `all ports occupied gives no grant and says so, logged once`() {
        range.forEach(::occupy)

        LogCapture(ThoreauMcp::class.java.name).use { log ->
            assertNull(mcp.prepareSession(project))
            assertNull(mcp.prepareSession(project))

            assertEquals(
                "No free port in ${range.first}–${range.last}; sessions start without Thoreau MCP",
                log.lines.single().second,
            )
        }
        assertEquals("No free port in ${range.first}–${range.last}", mcp.status.value)
        mcp.showStatus(project)
        assertEquals("No free port in ${range.first}–${range.last}", mcp.status.value)
    }

    @Test
    fun `disabled gives no grant and binds nothing, logged once`() {
        settings.write(project, McpSettings(range.first, enabled = false))

        LogCapture(ThoreauMcp::class.java.name).use { log ->
            assertNull(mcp.prepareSession(project))
            assertNull(mcp.prepareSession(project))

            assertEquals(1, log.lines.size)
        }
        assertEquals("Off", mcp.status.value)
        listen(range.first).close()
    }

    @Test
    fun `a port that cannot be stored still serves`() {
        Files.createDirectories(dir.resolve("projects")).resolve("newer.json").writeText(
            """{"version":2,"path":"${project.toAbsolutePath()}"}""",
        )

        LogCapture(ThoreauMcp::class.java.name).use { log ->
            val grant = prepare()

            assertEquals(200, listTools(grant).status)
            assertTrue(log.lines.any { "store" in it.second })
        }
    }

    @Test
    fun `a port taken between the probe and the start is skipped`() {
        occupy(range.first)
        var probes = 0
        // A probe that says yes to every port, as one that another process took right after it was probed.
        val racing = ThoreauMcp(store, range) { check(probes++ < 10) { "the same port again and again" }.let { true } }
        opened.add(racing)

        assertEquals(range.first + 1, assertNotNull(racing.prepareSession(project)).port)
    }

    @Test
    fun `a port taken on another loopback address only is used`() {
        // Skips where there is no IPv6 loopback to listen on.
        val other =
            runCatching { ServerSocket(range.first, 1, InetAddress.getByName("::1")) }.getOrNull()
        assumeTrue(other != null, "no IPv6 loopback")
        opened.add(other!!)

        assertEquals(range.first, prepare().port)
    }

    @Test
    fun `the app's bean takes its port from 28700 to 28799`() {
        val bean = ThoreauMcp(store).also(opened::add)

        assertTrue(assertNotNull(bean.prepareSession(project)).port in 28700..28799)
    }

    @Test
    fun `settings applied while nothing runs only change the status`() {
        settings.write(project, McpSettings(28712))

        mcp.settingsChanged(project)

        assertEquals("Port 28712 · starts with the first Docker Sandbox session", mcp.status.value)
    }

    @Test
    fun `a cleared port stops the server`() {
        val grant = prepare()
        settings.write(project, McpSettings())

        mcp.settingsChanged(project)

        assertEquals(REFUSED, listTools(grant).status)
    }

    @Test
    fun `the status before a session names the stored port`() {
        mcp.showStatus(project)
        assertEquals("Port picked automatically · starts with the first Docker Sandbox session", mcp.status.value)

        settings.write(project, McpSettings(28712))
        mcp.showStatus(project)
        assertEquals("Port 28712 · starts with the first Docker Sandbox session", mcp.status.value)

        settings.write(project, McpSettings(28712, enabled = false))
        mcp.showStatus(project)
        assertEquals("Off", mcp.status.value)
    }

    @Test
    fun `end revokes the token of that session only`() {
        val first = prepare()
        val second = prepare()

        mcp.end(first.session)

        assertEquals(401, listTools(first).status)
        assertEquals(200, listTools(second).status)
        assertEquals("Running on 127.0.0.1:${first.port} · 1 session", mcp.status.value)
    }

    @Test
    fun `the tab of a session is found from another thread until the session ends`() {
        val grant = prepare()
        val tab = StubTab()
        assertNull(mcp.tabOf(grant.session))

        mcp.attach(grant.session, tab)

        assertSame(tab, CompletableFuture.supplyAsync { mcp.tabOf(grant.session) }.get(10, TimeUnit.SECONDS))
        mcp.end(grant.session)
        assertNull(mcp.tabOf(grant.session))
    }

    @Test
    fun `a tab attached after its session ended is not kept`() {
        val grant = prepare()
        mcp.end(grant.session)

        mcp.attach(grant.session, StubTab())

        assertNull(mcp.tabOf(grant.session))
    }

    @Test
    fun `a changed port stops the server and revokes every token`() {
        val grant = prepare()
        mcp.attach(grant.session, StubTab())
        settings.write(project, McpSettings(range.last))

        mcp.settingsChanged(project)

        assertEquals(REFUSED, listTools(grant).status)
        assertNull(mcp.tabOf(grant.session))
        assertEquals("Port ${range.last} · starts with the first Docker Sandbox session", mcp.status.value)
        val next = prepare()
        assertEquals(range.last, next.port)
        assertEquals("Running on 127.0.0.1:${range.last} · 1 session", mcp.status.value)
        assertEquals(401, McpHttp { next.port }.post(token(grant), "tools/list", requestBody("tools/list")).status)
    }

    @Test
    fun `turning MCP off stops the server`() {
        val grant = prepare()
        settings.write(project, McpSettings(grant.port, enabled = false))

        mcp.settingsChanged(project)

        assertEquals(REFUSED, listTools(grant).status)
        assertEquals("Off", mcp.status.value)
    }

    @Test
    fun `settings that keep the port and the switch change nothing`() {
        val grant = prepare()

        mcp.settingsChanged(project)

        assertEquals(200, listTools(grant).status)
        assertEquals("Running on 127.0.0.1:${grant.port} · 1 session", mcp.status.value)
    }

    @Test
    fun `close stops the server`() {
        val grant = prepare()

        mcp.close()

        assertEquals(REFUSED, listTools(grant).status)
        assertEquals("Port ${grant.port} · starts with the first Docker Sandbox session", mcp.status.value)
        listen(grant.port).close()
    }
}
