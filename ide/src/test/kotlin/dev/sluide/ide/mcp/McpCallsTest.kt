package dev.sluide.ide.mcp

import dev.sluide.editors.core.TextRange
import dev.sluide.mcp.McpSessionGrant
import dev.sluide.mcp.McpSessionId
import dev.sluide.mcp.tools.McpRange
import dev.sluide.scratches.ScratchFiles
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.TimeoutException
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class McpCallsTest {
    @TempDir
    lateinit var folder: Path

    private val caller = McpSessionId("a")

    /** What the FX side was asked. */
    private val asked = mutableListOf<String>()
    private var opens = true
    private val ui =
        object : McpUi {
            override fun openBeside(
                file: Path,
                range: McpRange?,
                caller: McpSessionId,
            ): Boolean {
                asked += "open $file $range ${caller.value}"
                return opens
            }

            override fun showScratch(
                file: Path,
                caller: McpSessionId,
            ) {
                asked += "scratch ${file.fileName} ${caller.value}"
            }

            override fun notice(
                message: String,
                caller: McpSessionId,
            ) {
                asked += "notice $message ${caller.value}"
            }
        }

    private fun actions(hop: FxHop = FxHop(runLater = { it.run() })) = HoppingMcpActions(hop, ScratchFiles(folder), ui)

    @ParameterizedTest
    @CsvSource("false, true", "true, false", ", true")
    fun `files open on the side away from the session's tab, on the right without a tab`(
        tabOnRight: Boolean?,
        right: Boolean,
    ) {
        assertEquals(right, openOnRight(tabOnRight))
    }

    @Test
    fun `a tool's range is the view's, value by value`() {
        assertEquals(TextRange(1, 2, 3, 4), McpRange(1, 2, 3, 4).toTextRange())
    }

    @Test
    fun `a session gets the network rule, the config argument and the config in the environment only`() {
        val config = """{"mcpServers":{"thoreau":{"headers":{"Authorization":"Bearer s3cret"}}}}"""

        val addition = mcpSessionAddition(McpSessionGrant(caller, 28712, config), {}, {})

        assertEquals("sbx policy allow network localhost:28712 >/dev/null 2>&1; ", addition.prefix)
        assertEquals(" -- --mcp-config \"\$SLUIDE_MCP_CONFIG\"", addition.argumentsSuffix)
        assertEquals(mapOf("SLUIDE_MCP_CONFIG" to config), addition.environment)
        assertFalse("s3cret" in addition.prefix + addition.argumentsSuffix)
    }

    @Test
    fun `the FX side's answer is returned once the work ran there`() {
        val queued = mutableListOf<Runnable>()
        val hop =
            FxHop(runLater = {
                queued += it
                it.run()
            })

        assertEquals("done", hop.call { "done" })
        assertEquals(1, queued.size)
    }

    @Test
    fun `an exception of the FX work reaches the caller`() {
        val hop = FxHop(runLater = { Thread(it).start() })

        val thrown = assertFailsWith<IllegalStateException> { hop.call<Unit> { throw IllegalStateException("boom") } }

        assertEquals("boom", thrown.message)
    }

    @Test
    fun `an FX thread that does not answer gives a TimeoutException, and the work is not done later`() {
        val queued = mutableListOf<Runnable>()
        val hop = FxHop(50.milliseconds) { queued += it }
        var ran = false

        assertFailsWith<TimeoutException> { hop.call { ran = true } }
        queued.forEach(Runnable::run)

        assertFalse(ran)
    }

    @Test
    fun `an interrupted wait passes on, keeps the interrupt, and the work is not done later`() {
        val queued = mutableListOf<Runnable>()
        // Interrupted before the FX thread gets to the work, as a stopping server does with its request threads.
        val hop =
            FxHop(runLater = {
                queued += it
                Thread.currentThread().interrupt()
            })
        var ran = false

        assertFailsWith<InterruptedException> { hop.call { ran = true } }
        // Also clears the flag, for the tests that follow on this thread.
        assertTrue(Thread.interrupted(), "the interrupt flag is lost")
        queued.forEach(Runnable::run)

        assertFalse(ran)
    }

    @Test
    fun `work still queued when the hop is closed is not done`() {
        lateinit var hop: FxHop
        // Closed before the FX thread gets to the work, while the request thread still waits for it.
        hop =
            FxHop(50.milliseconds) {
                hop.close()
                it.run()
            }
        var ran = false

        val outcome = runCatching { hop.call { ran = true } }

        assertFalse(ran)
        assertTrue(outcome.exceptionOrNull() is TimeoutException, "$outcome")
    }

    @Test
    fun `opening a file asks the FX side and passes its answer on`() {
        opens = false
        assertFalse(actions().openFile(folder.resolve("a.txt"), McpRange(1, 0, 1, 0), caller))
        opens = true
        assertTrue(actions().openFile(folder.resolve("a.txt"), null, caller))

        val file = folder.resolve("a.txt")
        assertEquals(
            listOf("open $file McpRange(startLine=1, startColumn=0, endLine=1, endColumn=0) a", "open $file null a"),
            asked,
        )
    }

    @Test
    fun `a scratch gets a safe name and its content, is shown and answered by its bare name`() {
        val name = actions().createScratch("..pl:an*", "md", "# Plan", caller)

        assertEquals("pl_an_.md", name)
        assertEquals("# Plan", folder.resolve("from-agents").resolve(name).readText())
        assertEquals(listOf("scratch pl_an_.md a"), asked)
        assertNull(Path.of(name).parent)
    }

    @Test
    fun `two scratches of the same name both stay, the second with a number, and are answered by bare names`() {
        val names = listOf("first", "second").map { actions().createScratch("name", "md", it, caller) }

        assertEquals(listOf("name.md", "name_1.md"), names)
        val agents = folder.resolve("from-agents")
        assertEquals(listOf("first", "second"), names.map { agents.resolve(it).readText() })
    }

    @Test
    fun `a scratch that cannot be written shows nothing`() {
        val taken = folder.resolve("file").also { it.toFile().writeText("x") }
        val failing = HoppingMcpActions(FxHop(runLater = { it.run() }), ScratchFiles(taken), ui)

        assertFailsWith<IOException> { failing.createScratch("a", "md", "b", caller) }

        assertEquals(emptyList(), asked)
    }

    @Test
    fun `the notice row shows a message as one paragraph`() {
        assertEquals("a b c  d", noticeText("\n a\n\n  b\u2028c  d\n"))
    }

    @Test
    fun `a notification is told on the FX side`() {
        actions(FxHop(1.seconds) { it.run() }).notify("done", caller)

        assertEquals(listOf("notice done a"), asked)
    }
}
