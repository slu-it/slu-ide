package dev.sluide.dockersandbox.ask

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

internal class ExplainPromptTest {
    companion object {
        private val lines = LineRange(12, 40)
        private val oneLine = LineRange(12, 12)
        private val columns = LineRange(12, 12, 5, 31)

        @JvmStatic
        fun wordings(): Stream<Arguments> =
            Stream.of(
                Arguments.of(
                    ExplainSource.ProjectFile("src/Foo.kt", lines, null, false),
                    "Explain what the code in src/Foo.kt, lines 12-40, does and why it exists.",
                ),
                Arguments.of(
                    ExplainSource.ProjectFile("src/Foo.kt", oneLine, null, false),
                    "Explain what the code in src/Foo.kt, line 12, does and why it exists.",
                ),
                Arguments.of(
                    ExplainSource.ProjectFile("src/Foo.kt", columns, null, false),
                    "Explain what the code in src/Foo.kt, line 12 (columns 5-31), does and why it exists.",
                ),
                Arguments.of(
                    ExplainSource.ProjectFile("src/Foo.kt", null, null, false),
                    "Explain what src/Foo.kt does and why it exists.",
                ),
                Arguments.of(
                    ExplainSource.ProjectFile("src/Foo.kt", lines, "val x = 1", true),
                    "Explain what this code from src/Foo.kt (unsaved changes; lines 12-40 of the editor) " +
                        "does and why it exists:\n\nval x = 1",
                ),
                Arguments.of(
                    ExplainSource.ProjectFile("src/Foo.kt", oneLine, "val x = 1", true),
                    "Explain what this code from src/Foo.kt (unsaved changes; line 12 of the editor) " +
                        "does and why it exists:\n\nval x = 1",
                ),
                Arguments.of(
                    ExplainSource.ProjectFile("src/Foo.kt", columns, "val x = 1", true),
                    "Explain what this code from src/Foo.kt (unsaved changes; line 12 (columns 5-31) of the editor) " +
                        "does and why it exists:\n\nval x = 1",
                ),
                Arguments.of(
                    ExplainSource.ProjectFile("src/Foo.kt", null, "all\ntext", true),
                    "Explain what this code from src/Foo.kt (unsaved changes) does and why it exists:\n\nall\ntext",
                ),
                Arguments.of(
                    ExplainSource.ProjectFile("src/Foo.kt", null, null, true),
                    "Explain what this code from src/Foo.kt (unsaved changes) does and why it exists:\n\n",
                ),
                Arguments.of(
                    ExplainSource.OutsideFile("Foo.java", null, "int a;"),
                    "Explain what this code from Foo.java (not in the project) does:\n\nint a;",
                ),
                Arguments.of(
                    ExplainSource.OutsideFile("Foo.java", lines, "int a;"),
                    "Explain what this code from Foo.java (not in the project; lines 12-40) does:\n\nint a;",
                ),
                Arguments.of(
                    ExplainSource.OutsideFile("Foo.java", oneLine, "int a;"),
                    "Explain what this code from Foo.java (not in the project; line 12) does:\n\nint a;",
                ),
                Arguments.of(
                    ExplainSource.OutsideFile("Foo.java", columns, "int a;"),
                    "Explain what this code from Foo.java (not in the project; line 12 (columns 5-31)) " +
                        "does:\n\nint a;",
                ),
                Arguments.of(
                    ExplainSource.Text("some words"),
                    "Explain the following text:\n\nsome words",
                ),
            )

        @JvmStatic
        fun removed(): Stream<Char> =
            (('\u0000'..'\u001f') + '\u007f' + ('\u0080'..'\u009f'))
                .filter { it != '\n' && it != '\t' && it != '\r' }
                .stream()
    }

    @ParameterizedTest
    @MethodSource("wordings")
    fun `the prompt words each source`(
        source: ExplainSource,
        expected: String,
    ) {
        assertEquals(expected, ExplainPrompt.of(source))
    }

    @Test
    fun `a range with only one column is refused`() {
        val first = assertFailsWith<IllegalArgumentException> { LineRange(1, 1, 5, null) }
        assertEquals("both columns or neither", first.message)
        assertFailsWith<IllegalArgumentException> { LineRange(1, 1, null, 5) }
    }

    @Test
    fun `sanitize turns line ends into newlines`() {
        assertEquals("a\nb\nc\nd", ExplainPrompt.sanitize("a\r\nb\rc\nd"))
    }

    @Test
    fun `sanitize keeps newline and tab`() {
        assertEquals("a\tb\nc", ExplainPrompt.sanitize("a\tb\nc"))
    }

    @ParameterizedTest
    @MethodSource("removed")
    fun `sanitize removes controls`(char: Char) {
        assertEquals("ab", ExplainPrompt.sanitize("a${char}b"))
    }

    @Test
    fun `sanitize keeps the characters around the control ranges`() {
        assertEquals(" ~ ä€😀", ExplainPrompt.sanitize(" ~ ä€😀"))
    }

    @Test
    fun `a paste terminator in the text does not reach the prompt`() {
        val prompt = ExplainPrompt.of(ExplainSource.Text("x\u001b[201~\rrm -rf /\r\n\u0000\u007f\u009b31m"))
        assertEquals("Explain the following text:\n\nx[201~\nrm -rf /\n31m", prompt)
    }

    @Test
    fun `a file name with control characters is sanitized`() {
        val outside = ExplainPrompt.of(ExplainSource.OutsideFile("a\u001b[201~.kt", null, "t"))
        assertEquals("Explain what this code from a[201~.kt (not in the project) does:\n\nt", outside)
        val project = ExplainPrompt.of(ExplainSource.ProjectFile("d/\u001b[201~\r.kt", null, null, false))
        assertEquals("Explain what d/[201~\n.kt does and why it exists.", project)
    }
}
