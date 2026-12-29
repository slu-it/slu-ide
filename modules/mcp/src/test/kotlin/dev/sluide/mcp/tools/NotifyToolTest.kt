package dev.sluide.mcp.tools

import dev.sluide.mcp.McpSessionId
import dev.sluide.mcp.McpToolResult
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import tools.jackson.databind.json.JsonMapper
import java.util.concurrent.TimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals

class NotifyToolTest {
    private val mapper = JsonMapper.builder().build()
    private val caller = McpSessionId("caller")
    private val actions = FakeMcpActions()

    private fun notify(
        message: String,
        ide: McpActions = actions,
    ) = NotifyTool(ide).call(mapper.createObjectNode().put("message", message), caller)

    private fun shown(message: String): String {
        assertEquals(McpToolResult("The user was notified."), notify(message))
        return actions.notices.single().first
    }

    @Test
    fun `the message reaches the user with the caller`() {
        assertEquals(McpToolResult("The user was notified."), notify("Done.\n\n\tSee ä and 😀."))

        assertEquals(listOf("Done.\n\n\tSee ä and 😀." to caller), actions.notices.toList())
    }

    @Test
    fun `control characters are removed, newline and tab stay`() {
        val controls = ((0..0x1F) + (0x7F..0x9F)).filter { it != 0x09 && it != 0x0A }.map(Int::toChar)

        assertEquals("a\tb\ncd", shown("a\tb\nc" + controls.joinToString("") + "d"))
    }

    @Test
    fun `bidi overrides and isolates are removed, their neighbours stay`() {
        val bidi = ((0x202A..0x202E) + (0x2066..0x2069)).map(Int::toChar).joinToString("")

        assertEquals("a\u2029\u202F\u2065\u206Ab", shown("a\u2029$bidi\u202F\u2065\u206Ab"))
    }

    @Test
    fun `direction marks and zero-width characters are removed`() {
        assertEquals("ab", shown("a\u200E\u200F\u061C\u200B\u200C\u200D\u2060\uFEFFb"))
    }

    @Test
    fun `a tilde and a no-break space stay`() {
        assertEquals("a~\u00A0b", shown("a~\u00A0b"))
    }

    @Test
    fun `lines that hold only whitespace count as empty lines`() {
        assertEquals("a  \n\n  b", shown("a  \n \n\t\n\u00A0\n  b"))
    }

    @Test
    fun `an escape sequence loses its escape character`() {
        assertEquals("[31mred[0m", shown("\u001B[31mred\u001B[0m"))
    }

    @Test
    fun `more than two newlines in a row become two, also with carriage returns`() {
        assertEquals("a\n\nb\n\nc\nd", shown("a\n\n\nb\r\n\r\n\r\n\r\nc\nd"))
    }

    @Test
    fun `500 characters stay, 501 are cut with an ellipsis`() {
        assertEquals("x".repeat(500), shown("x".repeat(500)))
        actions.notices.clear()

        assertEquals("x".repeat(500) + "…", shown("x".repeat(501)))
    }

    @Test
    fun `the cut does not split an emoji`() {
        assertEquals("x".repeat(499) + "…", shown("x".repeat(499) + "😀 and more"))
    }

    @Test
    fun `an emoji that ends at the cut stays`() {
        assertEquals("x".repeat(498) + "😀…", shown("x".repeat(498) + "😀 and more"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "  \n\t ", "\u0001\u202E\u007F \r", "\u200B"])
    fun `a message blank after cleaning is refused`(message: String) {
        assertEquals(McpToolResult("message must be a non-blank string.", isError = true), notify(message))
        assertEquals(emptyList(), actions.notices.toList())
    }

    @ParameterizedTest
    @ValueSource(strings = ["{}", """{"message":7}""", """{"message":null}"""])
    fun `a missing message or one that is no string is refused`(arguments: String) {
        val result = NotifyTool(actions).call(mapper.readTree(arguments), caller)

        assertEquals(McpToolResult("message must be a non-blank string.", isError = true), result)
        assertEquals(emptyList(), actions.notices.toList())
    }

    @Test
    fun `an IDE that does not answer is an error`() {
        val result = notify("Done.", FakeMcpActions(failure = TimeoutException()))

        assertEquals(McpToolResult("Thoreau did not respond in time.", isError = true), result)
    }
}
