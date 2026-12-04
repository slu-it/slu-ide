package dev.sluide.dockersandbox.ask

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.nio.file.Path
import java.util.stream.Stream
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class ExplainSourceTest {
    @TempDir
    lateinit var root: Path

    private val project by lazy { root.resolve("proj").createDirectories() }

    private fun file(relative: String): Path {
        val path = project.resolve(relative)
        path.parent.createDirectories()
        return path.createFile()
    }

    companion object {
        private const val TEXT = "alpha\nbeta\ngamma"

        @JvmStatic
        fun ranges(): Stream<Arguments> =
            Stream.of(
                // text, start, end, expected range
                Arguments.of(TEXT, 6, 11, LineRange(2, 2)), // "beta\n": ends at column 0 of line 3
                Arguments.of(TEXT, 7, 11, LineRange(2, 2, 2, 4)), // "eta\n": partial line, newline not counted
                Arguments.of(TEXT, 6, 10, LineRange(2, 2)), // "beta": the whole line
                Arguments.of(TEXT, 7, 9, LineRange(2, 2, 2, 3)), // "et": columns
                Arguments.of(TEXT, 6, 7, LineRange(2, 2, 1, 1)), // "b": a single character
                Arguments.of(TEXT, 0, 8, LineRange(1, 2)), // "alpha\nbe": several lines
                Arguments.of(TEXT, 3, 13, LineRange(1, 3)), // partial first and last line
                Arguments.of(TEXT, 5, 8, LineRange(2, 2, 1, 2)), // starts at the newline of line 1
                Arguments.of(TEXT, 0, 16, LineRange(1, 3)), // everything
                Arguments.of(TEXT, 13, 16, LineRange(3, 3, 3, 5)), // "mma" at the very end, no trailing newline
                Arguments.of(TEXT, 11, 16, LineRange(3, 3)), // "gamma", the whole last line
                Arguments.of("a\n\nb", 2, 3, LineRange(2, 2)), // the empty line 2
                Arguments.of("alpha\nbeta", 5, 6, LineRange(1, 1)), // only the newline, ends at column 0
                Arguments.of("alpha\n\nb", 5, 7, LineRange(2, 2)), // two newlines: the empty line 2
                Arguments.of("alpha\n", 0, 6, LineRange(1, 1)), // "alpha\n" at the end of the text
                Arguments.of("a\nb\nc", 2, 3, LineRange(2, 2)), // a one-character line: its newline is right after
                Arguments.of(TEXT, 5, 10, LineRange(2, 2)), // starts on the newline of line 1: begins on line 2
                Arguments.of(TEXT, 5, 9, LineRange(2, 2, 1, 3)), // "\nbet": the newline is not counted
                Arguments.of("a\n\nb", 1, 3, LineRange(2, 2)), // "\n\n": the second line is the empty one
                Arguments.of("a\n\nb", 1, 4, LineRange(2, 3)), // "\n\nb"
                Arguments.of(TEXT, 9, 7, LineRange(2, 2, 2, 3)), // reversed offsets
                Arguments.of(TEXT, -5, 100, LineRange(1, 3)), // offsets outside the text
            )
    }

    @ParameterizedTest
    @MethodSource("ranges")
    fun `the range follows the selected offsets`(
        text: String,
        start: Int,
        end: Int,
        expected: LineRange,
    ) {
        val source = explainSource(file("A.kt"), project, true, text, start, end)
        assertEquals(expected, (source as? ExplainSource.ProjectFile)?.range)
    }

    @Test
    fun `no selection means no range and the whole text`() {
        val dirty = explainSource(file("A.kt"), project, true, TEXT, 7, 7)
        assertEquals(ExplainSource.ProjectFile("A.kt", null, TEXT, true), dirty)
        val outside = explainSource(root.resolve("scratch.kt"), project, false, TEXT, 0, 0)
        assertEquals(ExplainSource.OutsideFile("scratch.kt", null, TEXT), outside)
    }

    @Test
    fun `a saved project file carries a reference only`() {
        val source = explainSource(file("A.kt"), project, false, TEXT, 7, 9)
        assertEquals(ExplainSource.ProjectFile("A.kt", LineRange(2, 2, 2, 3), null, false), source)
    }

    @Test
    fun `a dirty project file carries the selected text`() {
        val source = explainSource(file("A.kt"), project, true, TEXT, 7, 9)
        assertEquals(ExplainSource.ProjectFile("A.kt", LineRange(2, 2, 2, 3), "et", true), source)
    }

    @Test
    fun `a text file is prose inside and outside the project`() {
        val inside = explainSource(file("a.md"), project, false, TEXT, 7, 9, prose = true)
        assertEquals(ExplainSource.ProjectFile("a.md", LineRange(2, 2, 2, 3), null, false, prose = true), inside)
        val outside = explainSource(root.resolve("notes.txt"), project, false, TEXT, 7, 9, prose = true)
        assertEquals(ExplainSource.OutsideFile("notes.txt", LineRange(2, 2, 2, 3), "et", prose = true), outside)
    }

    @Test
    fun `a nested file gets a slash path`() {
        val source = explainSource(file("src/main/B.kt"), project, false, TEXT, 0, 0)
        assertEquals(ExplainSource.ProjectFile("src/main/B.kt", null, null, false), source)
    }

    @Test
    fun `a file in a sibling folder with the same prefix is outside`() {
        val other =
            root
                .resolve("proj2")
                .createDirectories()
                .resolve("A.kt")
                .createFile()
        file("Z.kt")
        val source = explainSource(other, project, false, TEXT, 7, 9)
        assertEquals(ExplainSource.OutsideFile("A.kt", LineRange(2, 2, 2, 3), "et"), source)
    }

    @Test
    fun `the project folder itself is not a project file`() {
        val source = explainSource(project, project, false, TEXT, 0, 0)
        assertEquals(ExplainSource.OutsideFile(project.fileName.toString(), null, TEXT), source)
    }

    @Test
    fun `a link inside the project that points outside is outside`() {
        val target =
            root
                .resolve("elsewhere")
                .createDirectories()
                .resolve("T.kt")
                .createFile()
        val link = project.resolve("link.kt")
        try {
            link.createSymbolicLinkPointingTo(target)
        } catch (e: UnsupportedOperationException) {
            assumeTrue(false, "symbolic links are not supported: $e")
        } catch (e: java.io.IOException) {
            assumeTrue(false, "symbolic links cannot be created: $e")
        }
        val source = explainSource(link, project, false, TEXT, 0, 0)
        assertEquals(ExplainSource.OutsideFile("link.kt", null, TEXT), source)
    }

    @Test
    fun `a project reached through a link names the file below the real folder`() {
        val file = file("src/A.kt")
        val linked = root.resolve("linked")
        try {
            linked.createSymbolicLinkPointingTo(project)
        } catch (e: UnsupportedOperationException) {
            assumeTrue(false, "symbolic links are not supported: $e")
        } catch (e: java.io.IOException) {
            assumeTrue(false, "symbolic links cannot be created: $e")
        }
        val expected = ExplainSource.ProjectFile("src/A.kt", null, null, false)
        assertEquals(expected, explainSource(linked.resolve("src/A.kt"), project, false, TEXT, 0, 0))
        assertEquals(expected, explainSource(linked.resolve("src/A.kt"), linked, false, TEXT, 0, 0))
        assertEquals(expected, explainSource(file, linked, false, TEXT, 0, 0))
    }

    @Test
    fun `a path with dots that resolves inside the project is inside`() {
        file("A.kt")
        file("src/B.kt")
        val source = explainSource(project.resolve("src/../A.kt"), project, false, TEXT, 0, 0)
        assertEquals(ExplainSource.ProjectFile("A.kt", null, null, false), source)
    }

    @Test
    fun `a path with dots that leaves the project is outside`() {
        val outside = root.resolve("O.kt").createFile()
        file("src/B.kt")
        val source = explainSource(project.resolve("src/../../O.kt"), project, false, TEXT, 0, 0)
        assertEquals(ExplainSource.OutsideFile("O.kt", null, TEXT), source)
        assertEquals(outside.toRealPath(), project.resolve("src/../../O.kt").toRealPath())
    }

    @Test
    fun `a missing file is outside`() {
        val source = explainSource(project.resolve("Gone.kt"), project, true, TEXT, 0, 0)
        assertEquals(ExplainSource.OutsideFile("Gone.kt", null, TEXT), source)
    }

    @Test
    fun `a missing project folder makes every file outside`() {
        val a = file("A.kt")
        assertEquals(ExplainSource.OutsideFile("A.kt", null, TEXT), explainSource(a, null, false, TEXT, 0, 0))
        val gone = root.resolve("nowhere")
        assertEquals(ExplainSource.OutsideFile("A.kt", null, TEXT), explainSource(a, gone, false, TEXT, 0, 0))
    }

    @Test
    fun `a file without a name gets an empty name`() {
        val source = explainSource(root.root, null, false, TEXT, 0, 0)
        assertEquals(ExplainSource.OutsideFile("", null, TEXT), source)
    }

    @Test
    fun `no file at all is plain text whatever the project`() {
        assertEquals(ExplainSource.Text("et"), explainSource(null, project, false, TEXT, 7, 9))
        assertEquals(ExplainSource.Text(TEXT), explainSource(null, null, true, TEXT, 3, 3))
    }

    @Test
    fun `the file name of an outside file never carries the host path`() {
        val scratch = root.resolve("home/me/.sluide/scratch/S.java").also { it.parent.createDirectories() }
        scratch.writeText("x")
        val source = explainSource(scratch, project, false, TEXT, 0, 0) as? ExplainSource.OutsideFile
        assertEquals("S.java", source?.fileName)
        assertNull(source?.range)
    }
}
