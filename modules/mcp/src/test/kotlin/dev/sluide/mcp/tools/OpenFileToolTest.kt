package dev.sluide.mcp.tools

import dev.sluide.mcp.McpSessionId
import dev.sluide.mcp.McpToolResult
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeoutException
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class OpenFileToolTest {
    @TempDir
    lateinit var temp: Path

    private val mapper = JsonMapper.builder().build()
    private val caller = McpSessionId("caller")
    private val actions = FakeMcpActions()
    private lateinit var project: Path
    private lateinit var outside: Path

    @BeforeTest
    fun folders() {
        // Real paths: macOS reaches its temp folder through a link.
        val root = temp.toRealPath()
        project = Files.createDirectories(root.resolve("project"))
        Files.createDirectories(project.resolve("src"))
        Files.writeString(project.resolve("src/Main.kt"), "fun main() = Unit\n")
        outside = Files.writeString(root.resolve("outside.txt"), "secret")
    }

    private fun arguments(
        path: String?,
        more: String = "",
    ): ObjectNode {
        val node = mapper.readTree("{$more}") as ObjectNode
        path?.let { node.put("path", it) }
        return node
    }

    private fun open(
        path: String?,
        more: String = "",
        folder: Path? = project,
        ide: McpActions = actions,
    ): McpToolResult = OpenFileTool({ folder }, ide).call(arguments(path, more), caller)

    private fun link(
        link: Path,
        target: Path,
    ) {
        val created =
            try {
                Files.createSymbolicLink(link, target)
                true
            } catch (_: UnsupportedOperationException) {
                false
            } catch (_: IOException) {
                false
            }
        assumeTrue(created, "no symbolic links here")
    }

    private fun assertRefused(
        text: String,
        result: McpToolResult,
    ) {
        assertEquals(McpToolResult(text, isError = true), result)
        assertEquals(emptyList(), actions.opened.toList())
    }

    @Test
    fun `a relative path opens the file in the project`() {
        val result = open("src/Main.kt")

        assertEquals(McpToolResult("Opened src/Main.kt in Thoreau."), result)
        assertEquals(listOf(Opened(project.resolve("src/Main.kt"), null, caller)), actions.opened.toList())
    }

    @Test
    fun `an absolute path inside the project opens the file`() {
        val file = project.resolve("src/Main.kt")

        val result = open(file.toString())

        assertEquals(McpToolResult("Opened src/Main.kt in Thoreau."), result)
        assertEquals(listOf(Opened(file, null, caller)), actions.opened.toList())
    }

    @Test
    fun `a project reached through a link gives the file under the folder's own name`() {
        val linked = temp.resolve("linked")
        link(linked, project)

        open("src/Main.kt", folder = linked)
        open(project.resolve("src/Main.kt").toString(), folder = linked)

        val expected = linked.resolve("src/Main.kt")
        assertEquals(listOf(expected, expected), actions.opened.map { it.file })
    }

    @Test
    fun `a link inside the project opens its target`() {
        link(project.resolve("alias.kt"), project.resolve("src/Main.kt"))

        val result = open("alias.kt")

        assertEquals(McpToolResult("Opened src/Main.kt in Thoreau."), result)
        assertEquals(listOf(project.resolve("src/Main.kt")), actions.opened.map { it.file })
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            """ "line":12                                            | 11,0,11,0 | at line 12 """,
            """ "line":12,"column":5                                 | 11,4,11,4 | at line 12 """,
            """ "line":3,"column":2,"endLine":4,"endColumn":7        | 2,1,3,6   | at line 3 """,
            """ "line":2147483647,"column":1                         | 2147483646,0,2147483646,0 | at line 2147483647 """,
        ],
    )
    fun `line and column become a 0-based range`(
        more: String,
        range: String,
        place: String,
    ) {
        val result = open("src/Main.kt", more)

        val (startLine, startColumn, endLine, endColumn) = range.split(",").map(String::toInt)
        assertEquals(McpRange(startLine, startColumn, endLine, endColumn), actions.opened.single().range)
        assertEquals(McpToolResult("Opened src/Main.kt $place in Thoreau."), result)
    }

    @Test
    fun `no project folder is refused`() {
        assertRefused("No project folder is open in Thoreau.", open("src/Main.kt", folder = null))
    }

    @Test
    fun `a project folder that is gone is refused`() {
        assertRefused("No project folder is open in Thoreau.", open("src/Main.kt", folder = temp.resolve("gone")))
    }

    @Test
    fun `a relative path leading out of the project is refused`() {
        assertRefused("../outside.txt leads out of the project folder.", open("../outside.txt"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["outside.txt", "missing.txt"])
    fun `an absolute path elsewhere is refused, whether it exists or not`(name: String) {
        val path = outside.resolveSibling(name).toString()

        assertRefused("$path is not inside the project folder.", open(path))
    }

    @Test
    fun `a sibling folder whose name starts like the project's is elsewhere`() {
        val sibling = Files.createDirectories(project.resolveSibling("project-old"))
        val file = Files.writeString(sibling.resolve("a.txt"), "a").toString()

        assertRefused("$file is not inside the project folder.", open(file))
    }

    @ParameterizedTest
    @ValueSource(strings = ["outside.txt", "missing.txt"])
    fun `a link leading out of the project is refused, whether its target exists or not`(name: String) {
        link(project.resolve("link"), outside.resolveSibling(name))

        assertRefused("link leads out of the project folder through a symbolic link.", open("link"))
    }

    @Test
    fun `a link leading out on the way to a missing file is refused as a link`() {
        link(project.resolve("out"), outside.parent)

        assertRefused(
            "out/missing.txt leads out of the project folder through a symbolic link.",
            open("out/missing.txt"),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["x", "missing"])
    fun `two dots after a linked project folder do not look outside it`(name: String) {
        // home/proj links to data/p: followed as written, home/proj/../proj would be data/proj.
        val data = Files.createDirectories(temp.toRealPath().resolve("data"))
        val target = Files.createDirectories(data.resolve("p"))
        Files.writeString(Files.createDirectories(data.resolve("proj")).resolve("x"), "secret")
        val linked = Files.createDirectories(temp.toRealPath().resolve("home")).resolve("proj")
        link(linked, target)

        assertRefused("There is no file ../proj/$name in the project.", open("../proj/$name", folder = linked))
    }

    @Test
    fun `an end before the start is passed on as it is`() {
        open("src/Main.kt", """ "line":4,"column":7,"endLine":3,"endColumn":2 """)

        assertEquals(McpRange(3, 6, 2, 1), actions.opened.single().range)
    }

    @Test
    fun `a folder is refused`() {
        assertRefused("src is not a file; open_file opens files only.", open("src"))
    }

    @Test
    fun `a missing file is refused`() {
        assertRefused("There is no file src/Missing.kt in the project.", open("src/Missing.kt"))
    }

    @Test
    fun `a missing file in a project reached through a link is missing, not a link`() {
        val linked = temp.resolve("linked")
        link(linked, project)

        assertRefused("There is no file nope.kt in the project.", open("nope.kt", folder = linked))
    }

    @Test
    fun `a path with a NUL character is refused`() {
        assertRefused("The path is not a valid file path.", open("a\u0000b"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "   "])
    fun `a blank path is refused`(path: String) {
        assertRefused("path must be a non-blank string of at most 4096 characters.", open(path))
    }

    @Test
    fun `a path of 4097 characters is refused and one of 4096 is looked up`() {
        // Short segments: the file system limits each name.
        val path = "a/".repeat(2048)

        assertRefused("path must be a non-blank string of at most 4096 characters.", open(path + "b"))
        assertEquals("There is no file $path in the project.", open(path).text)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", """ "path":7 """, """ "path":null """])
    fun `a missing path or one that is no string is refused`(more: String) {
        assertRefused("path must be a non-blank string of at most 4096 characters.", open(null, more))
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            """ "line":"3"                                    | line """,
            """ "line":3.0                                    | line """,
            """ "line":null                                   | line """,
            """ "line":0                                      | line """,
            """ "line":-1                                     | line """,
            """ "line":2147483648                             | line """,
            """ "line":1,"column":0                           | column """,
            """ "line":1,"column":1,"endLine":0,"endColumn":1 | endLine """,
            """ "line":1,"column":1,"endLine":1,"endColumn":0 | endColumn """,
        ],
    )
    fun `a line or column that is no positive integer is refused`(
        more: String,
        argument: String,
    ) {
        assertRefused("$argument must be an integer from 1 to 2147483647.", open("src/Main.kt", more))
    }

    @ParameterizedTest
    @ValueSource(strings = [""" "column":2 """, """ "column":2,"endLine":1,"endColumn":2 """])
    fun `a column without a line is refused`(more: String) {
        assertRefused("column needs line.", open("src/Main.kt", more))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            """ "line":1,"column":1,"endLine":2 """,
            """ "line":1,"column":1,"endColumn":2 """,
            """ "line":1,"endLine":2,"endColumn":2 """,
            """ "endLine":2,"endColumn":2 """,
        ],
    )
    fun `an end without all four of line, column, endLine and endColumn is refused`(more: String) {
        assertRefused("endLine and endColumn need each other, line and column.", open("src/Main.kt", more))
    }

    @Test
    fun `a file the IDE cannot show is an error`() {
        val result = open("src/Main.kt", ide = FakeMcpActions(opens = false))

        assertEquals(McpToolResult("Thoreau cannot show this file.", isError = true), result)
    }

    @Test
    fun `an IDE that does not answer is an error`() {
        val result = open("src/Main.kt", ide = FakeMcpActions(failure = TimeoutException()))

        assertEquals(McpToolResult("Thoreau did not respond in time.", isError = true), result)
    }
}
