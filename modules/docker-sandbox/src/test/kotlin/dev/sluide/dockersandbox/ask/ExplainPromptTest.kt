package dev.sluide.dockersandbox.ask

import dev.sluide.dockersandbox.CommitQuestion
import dev.sluide.dockersandbox.QuestionCommit
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.nio.file.Path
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
                Arguments.of(
                    ExplainSource.ProjectFile("docs/a.md", lines, null, false, prose = true),
                    "Explain what the text in docs/a.md, lines 12-40, says and what it is for.",
                ),
                Arguments.of(
                    ExplainSource.ProjectFile("docs/a.md", null, null, false, prose = true),
                    "Explain what docs/a.md says and what it is for.",
                ),
                Arguments.of(
                    ExplainSource.ProjectFile("docs/a.md", columns, "Some words", true, prose = true),
                    "Explain what this text from docs/a.md (unsaved changes; line 12 (columns 5-31) of the editor) " +
                        "says and what it is for:\n\nSome words",
                ),
                Arguments.of(
                    ExplainSource.ProjectFile("docs/a.md", null, "all\nwords", true, prose = true),
                    "Explain what this text from docs/a.md (unsaved changes) says and what it is for:\n\nall\nwords",
                ),
                // The wording follows prose, never the file name.
                Arguments.of(
                    ExplainSource.OutsideFile("notes.txt", null, "Words."),
                    "Explain what this code from notes.txt (not in the project) does:\n\nWords.",
                ),
                Arguments.of(
                    ExplainSource.OutsideFile("notes.txt", lines, "Words.", prose = true),
                    "Explain what this text from notes.txt (not in the project; lines 12-40) says:\n\nWords.",
                ),
            )

        private fun commit(
            subject: String = "Fix it",
            merge: Boolean = false,
            file: String? = null,
            oldPath: String? = null,
        ) = CommitQuestion(Path.of("/r"), listOf(QuestionCommit("abc123", subject, merge)), file, oldPath)

        private fun commits(vararg commits: QuestionCommit) = CommitQuestion(Path.of("/r"), commits.toList())

        private const val MERGE_NOTE = " It is a merge commit: compare it with its first parent."

        @JvmStatic
        fun commitWordings(): Stream<Arguments> =
            Stream.of(
                Arguments.of(commit(), "", "Explain commit abc123 (\"Fix it\"): what it changes and why."),
                Arguments.of(commit(subject = " \t"), "", "Explain commit abc123: what it changes and why."),
                Arguments.of(
                    commit(),
                    "libs/x",
                    "Explain commit abc123 (\"Fix it\") of the repository in libs/x: what it changes and why.",
                ),
                Arguments.of(
                    commit(subject = ""),
                    "libs/x",
                    "Explain commit abc123 of the repository in libs/x: what it changes and why.",
                ),
                Arguments.of(
                    commit(file = "src/A.kt"),
                    "",
                    "Explain the changes commit abc123 (\"Fix it\") made to src/A.kt: what they do and why.",
                ),
                Arguments.of(
                    commit(file = "src/A.kt", oldPath = "src/B.kt"),
                    "",
                    "Explain the changes commit abc123 (\"Fix it\") made to src/A.kt (renamed from src/B.kt): " +
                        "what they do and why.",
                ),
                Arguments.of(
                    commit(file = "src/A.kt", oldPath = "old/B.kt"),
                    "libs/x",
                    "Explain the changes commit abc123 (\"Fix it\") made to libs/x/src/A.kt " +
                        "(renamed from libs/x/old/B.kt): what they do and why.",
                ),
                Arguments.of(
                    commit(file = "A.kt", subject = ""),
                    "libs/x",
                    "Explain the changes commit abc123 made to libs/x/A.kt: what they do and why.",
                ),
                Arguments.of(
                    commit(merge = true),
                    "",
                    "Explain commit abc123 (\"Fix it\"): what it changes and why.$MERGE_NOTE",
                ),
                Arguments.of(
                    commit(merge = true, file = "A.kt"),
                    "",
                    "Explain the changes commit abc123 (\"Fix it\") made to A.kt: what they do and why.$MERGE_NOTE",
                ),
            )

        @JvmStatic
        fun severalWordings(): Stream<Arguments> =
            Stream.of(
                Arguments.of(
                    commits(QuestionCommit("c3", "Third", false), QuestionCommit("c2", "Second", false)),
                    "",
                    "Explain these 2 commits, oldest first: what each changes, how they fit together and why." +
                        "\n\n- c2 (\"Second\")\n- c3 (\"Third\")",
                ),
                Arguments.of(
                    commits(
                        QuestionCommit("c3", "", false),
                        QuestionCommit("c2", "Merge it", true),
                        QuestionCommit("c1", " ", false),
                    ),
                    "libs/x",
                    "Explain these 3 commits of the repository in libs/x, oldest first: what each changes, " +
                        "how they fit together and why.\n\n- c1\n- c2 (\"Merge it\") " +
                        "(merge commit: compare it with its first parent)\n- c3",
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

    @ParameterizedTest
    @MethodSource("commitWordings")
    fun `the prompt words each commit question`(
        question: CommitQuestion,
        repositoryPath: String,
        expected: String,
    ) {
        assertEquals(expected, ExplainPrompt.ofCommit(question, repositoryPath))
    }

    @ParameterizedTest
    @MethodSource("severalWordings")
    fun `several commits are listed oldest first`(
        question: CommitQuestion,
        repositoryPath: String,
        expected: String,
    ) {
        assertEquals(expected, ExplainPrompt.ofCommit(question, repositoryPath))
    }

    @Test
    fun `every subject of several commits is sanitized`() {
        val prompt =
            ExplainPrompt.ofCommit(
                commits(QuestionCommit("b", "x\u001b[201~\r\ny", false), QuestionCommit("a", "q\u0000", false)),
                "",
            )
        assertEquals(
            "Explain these 2 commits, oldest first: what each changes, how they fit together and why." +
                "\n\n- a (\"q\")\n- b (\"x[201~\ny\")",
            prompt,
        )
    }

    @Test
    fun `a question needs commits and a file needs exactly one`() {
        val none = assertFailsWith<IllegalArgumentException> { CommitQuestion(Path.of("/r"), emptyList()) }
        assertEquals("no commits", none.message)
        val two = listOf(QuestionCommit("a", "s", false), QuestionCommit("b", "s", false))
        val file = assertFailsWith<IllegalArgumentException> { CommitQuestion(Path.of("/r"), two, "f") }
        assertEquals("a file needs exactly one commit", file.message)
        val one = listOf(QuestionCommit("a", "s", false))
        val old = assertFailsWith<IllegalArgumentException> { CommitQuestion(Path.of("/r"), one, oldPath = "o") }
        assertEquals("an old path needs a file", old.message)
    }

    @Test
    fun `a commit subject cannot end the paste or carry controls`() {
        val prompt = ExplainPrompt.ofCommit(commit(subject = "x\u001b[201~\ry\r\nz\u0000"), "")
        assertEquals("Explain commit abc123 (\"x[201~\ny\nz\"): what it changes and why.", prompt)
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
