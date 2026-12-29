package dev.sluide.mcp.tools

import dev.sluide.mcp.McpSessionId
import dev.sluide.mcp.McpToolResult
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import java.io.IOException
import java.util.concurrent.TimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals

private const val MIB = 1024 * 1024

class CreateScratchToolTest {
    private val mapper = JsonMapper.builder().build()
    private val caller = McpSessionId("caller")
    private val actions = FakeMcpActions(scratchName = "draft-2.md")

    private fun arguments(
        name: String = "draft",
        extension: String = "md",
        content: String = "# Draft",
    ): ObjectNode =
        mapper
            .createObjectNode()
            .put("name", name)
            .put("extension", extension)
            .put("content", content)

    private fun create(
        arguments: ObjectNode,
        ide: McpActions = actions,
    ) = CreateScratchTool(ide).call(arguments, caller)

    private fun assertRefused(
        text: String,
        result: McpToolResult,
    ) {
        assertEquals(McpToolResult(text, isError = true), result)
        assertEquals(emptyList(), actions.scratches.toList())
    }

    @ParameterizedTest
    @ValueSource(strings = ["md", "KTS", "7z", "abcdefghij123456"])
    fun `a scratch file is created and named to the agent`(extension: String) {
        val result = create(arguments(extension = extension))

        assertEquals(McpToolResult("Created scratch file draft-2.md and opened it in Thoreau."), result)
        assertEquals(listOf(Scratch("draft", extension, "# Draft", caller)), actions.scratches.toList())
    }

    @ParameterizedTest
    @ValueSource(strings = ["", ".md", "a/b", "ä", "abcdefghij1234567", "md\n", "a b"])
    fun `an extension of other than 1 to 16 letters and digits is refused`(extension: String) {
        assertRefused(
            "extension must be 1 to 16 letters and digits, without a dot.",
            create(arguments(extension = extension)),
        )
    }

    @ParameterizedTest
    @ValueSource(ints = [1, 100])
    fun `a name of 1 to 100 characters is taken as it is`(length: Int) {
        create(arguments(name = "n".repeat(length)))

        assertEquals("n".repeat(length), actions.scratches.single().baseName)
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 101])
    fun `a name of no or more than 100 characters is refused`(length: Int) {
        assertRefused("name must be 1 to 100 characters.", create(arguments(name = "n".repeat(length))))
    }

    @Test
    fun `hidden characters are removed from the name`() {
        val hidden =
            "\u0000\t\n\u001B\u007F\u0085\u2028\u2029" +
                "\u202E\u2066\u200E\u200F\u061C\u200B\u200C\u200D\u2060\uFEFF"

        create(arguments(name = "a${hidden}b c"))

        assertEquals("ab c", actions.scratches.single().baseName)
    }

    @ParameterizedTest
    @ValueSource(strings = ["x/../y", "a\\b", "/", ".", "..", ".\u200B.", "\u202E", "   "])
    fun `a name with a path separator, of dots only or of hidden characters only is refused`(name: String) {
        assertRefused(
            "name must be a file name without / or \\, not \".\" or \"..\", with visible characters.",
            create(arguments(name = name)),
        )
    }

    @Test
    fun `the name's length counts characters, not UTF-16 units`() {
        create(arguments(name = "😀".repeat(100)))

        assertEquals("😀".repeat(100), actions.scratches.single().baseName)
        actions.scratches.clear()
        assertRefused("name must be 1 to 100 characters.", create(arguments(name = "😀".repeat(101))))
    }

    @Test
    fun `content of exactly 1 MiB of UTF-8 is created, also when empty content is`() {
        // Two bytes each.
        val content = "é".repeat(MIB / 2)

        create(arguments(content = content))
        create(arguments(content = ""))

        assertEquals(listOf(content, ""), actions.scratches.map { it.content })
    }

    @Test
    fun `content of 1 MiB and a byte of UTF-8 is refused`() {
        val content = "é".repeat(MIB / 2) + "a"

        assertRefused("content must be at most 1 MiB as UTF-8.", create(arguments(content = content)))
    }

    @ParameterizedTest
    @ValueSource(strings = ["name", "extension", "content"])
    fun `a missing argument or one that is no string is refused`(argument: String) {
        val expected =
            mapOf(
                "name" to "name must be 1 to 100 characters.",
                "extension" to "extension must be 1 to 16 letters and digits, without a dot.",
                "content" to "content must be at most 1 MiB as UTF-8.",
            ).getValue(argument)

        assertRefused(expected, create(arguments().apply { remove(argument) }))
        assertRefused(expected, create(arguments().put(argument, 7)))
    }

    @Test
    fun `a scratch file that cannot be created is an error without the exception's message`() {
        val result = create(arguments(), FakeMcpActions(failure = IOException("/home/someone/.sluide is full")))

        assertEquals(McpToolResult("The scratch file could not be created.", isError = true), result)
    }

    @Test
    fun `an IDE that does not answer is an error`() {
        val result = create(arguments(), FakeMcpActions(failure = TimeoutException()))

        assertEquals(McpToolResult("Thoreau did not respond in time.", isError = true), result)
    }
}
