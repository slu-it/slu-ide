package dev.sluide.pythontests.editor

import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.logging.Level
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds

private const val TWO_KINDS = "def test_a():\n    pass\n\nif __name__ == \"__main__\":\n    pass\n"

/** When an editor's text is scanned, and which of the answers shows. */
class PythonScansTest {
    @TempDir
    lateinit var dir: Path

    private val executor = HeldExecutor()
    private val delays = HeldDelays()
    private val answers = mutableListOf<() -> Unit>()

    /** Which of the file's paths hold tests and which run as a script. */
    private var tests: (Path) -> Boolean = { true }
    private var script: (Path) -> Boolean = { true }
    private val scanned = mutableListOf<String>()
    private var failing = false

    private val file get() = dir.resolve("test_a.py")

    private fun editor(text: String = TWO_KINDS) = FakePythonEditor(file, text)

    private fun scans(editor: FakePythonEditor) =
        PythonScans(editor, { tests(it) }, { script(it) }, executor, { answers += it }, delays.schedule) { file, text ->
            scanned += text
            if (failing) error("broken")
            scanFile(file, text)
        }

    private fun answer() {
        executor.runAll()
        while (answers.isNotEmpty()) answers.removeFirst()()
    }

    private fun labels(scans: PythonScans) =
        scans.marks.marks.values
            .map { it.label }

    private fun replace(
        editor: FakePythonEditor,
        text: String,
    ) = editor.edit(0, editor.currentText.length, text)

    @Test
    fun `attaching scans at once, off the calling thread, the text as it was then`() {
        val editor = editor()
        val scans = scans(editor)
        editor.currentText = "def test_later(): pass\n"

        assertEquals(emptyList(), scanned, "not scanned on the calling thread")
        answer()

        assertEquals(listOf(TWO_KINDS), scanned)
        assertEquals(listOf("Run Test test_a", "Run test_a.py"), labels(scans))
        assertEquals(listOf("test_a"), scans.runnables.first().names)
    }

    @Test
    fun `a burst of changes scans once, 300 ms after the last`() {
        val editor = editor()
        val scans = scans(editor)
        answer()
        scanned.clear()

        replace(editor, "def test_b(): pass\n")
        replace(editor, "def test_c(): pass\n")

        assertEquals(listOf(300.milliseconds), delays.waiting.map { it.length })
        answer()
        assertEquals(emptyList(), scanned, "not before the pause passed")
        delays.pass()
        answer()
        assertEquals(listOf("def test_c(): pass\n"), scanned)
        assertEquals(listOf("Run Test test_c"), labels(scans))
    }

    @Test
    fun `an older scan's answer that comes after a newer request is dropped`() {
        val editor = editor("def test_old(): pass\n")
        val scans = scans(editor)
        replace(editor, "def test_new(): pass\n")
        delays.pass()

        val (older, newer) = executor.tasks.toList()
        executor.tasks.clear()
        newer.run()
        older.run()
        answer()

        assertEquals(listOf("Run Test test_new"), labels(scans))
    }

    @Test
    fun `a move scans at once, drops the running scan and the waiting delay`() {
        val editor = editor()
        val scans = scans(editor)
        replace(editor, TWO_KINDS)

        editor.fileProperty.set(dir.resolve("test_moved.py"))

        assertEquals(emptyList(), delays.waiting)
        assertEquals(2, executor.tasks.size)
        executor.tasks.removeLast()
        answer()
        assertEquals(emptyList(), labels(scans), "the old file's answer")
    }

    @Test
    fun `a move gives the marks the new file's name`() {
        val editor = editor()
        val scans = scans(editor)
        answer()

        editor.fileProperty.set(dir.resolve("test_moved.py"))

        assertEquals(listOf("Run Test test_a", "Run test_moved.py"), labels(scans), "before the new scan answered")
    }

    @Test
    fun `a disposed editor drops the running scan, the waiting delay and follows nothing more`() {
        val editor = editor()
        val scans = scans(editor)
        replace(editor, TWO_KINDS)

        scans.close()
        answer()
        editor.fileProperty.set(dir.resolve("test_moved.py"))

        assertEquals(emptyList(), labels(scans))
        assertEquals(emptyList(), delays.waiting)
        assertEquals(0, editor.changeSubscribers)
        assertEquals(0, editor.saveSubscribers)
        assertEquals(emptyList(), executor.tasks)
    }

    @Test
    fun `once the window's executor is shut down a change and a move do nothing`() {
        val editor = editor()
        val scans = scans(editor)
        answer()
        executor.shutdown()

        replace(editor, "x = 1\n")
        delays.pass()
        editor.fileProperty.set(dir.resolve("a.txt"))

        assertEquals(listOf("Run Test test_a", "Run test_a.py"), labels(scans))
    }

    @Test
    fun `tests show only where appliesTo, main only where runsScript`() {
        script = { false }
        val testFile = scans(editor())
        script = { true }
        tests = { false }
        val scriptFile = scans(editor())
        // Read when the scan was asked for, on the calling thread: not what holds when the answer comes.
        tests = { true }
        script = { true }
        answer()

        assertEquals(listOf("Run Test test_a"), labels(testFile))
        assertEquals(listOf("Run test_a.py"), labels(scriptFile))
    }

    @Test
    fun `a file that offers neither is not scanned, and scanned once a move makes it offer something`() {
        tests = { it.fileName.toString().startsWith("test_") }
        script = { false }
        val editor = editor().apply { fileProperty.set(dir.resolve("a.py")) }
        val scans = scans(editor)

        assertEquals(emptyList(), executor.tasks)
        editor.fileProperty.set(file)
        answer()

        assertEquals(listOf("Run Test test_a"), labels(scans))
    }

    @Test
    fun `a file moved to where it offers nothing loses its marks at once`() {
        tests = { it.fileName.toString().startsWith("test_") }
        script = { false }
        val editor = editor()
        val scans = scans(editor)
        answer()

        editor.fileProperty.set(dir.resolve("a.py"))

        assertEquals(emptyList(), labels(scans))
        assertEquals(emptyList(), scans.runnables)
        assertEquals(emptyList(), executor.tasks)
    }

    @Test
    fun `a file moved to another type loses its marks, whatever the predicates say`() {
        val editor = editor()
        val scans = scans(editor)
        answer()

        editor.fileProperty.set(dir.resolve("a.txt"))

        assertEquals(emptyList(), labels(scans))
        assertEquals(emptyList(), executor.tasks)
    }

    @Test
    fun `a save scans again, so a file that was gone meanwhile gets its marks back`() {
        val editor = editor()
        val scans = scans(editor)
        answer()
        // The predicates need the file on disk: an edit while it is gone drops the marks.
        tests = { false }
        script = { false }
        replace(editor, TWO_KINDS + "# gone\n")
        delays.pass()
        answer()
        assertEquals(emptyList(), labels(scans))

        tests = { true }
        script = { true }
        editor.saved()
        answer()

        assertEquals(listOf("Run Test test_a", "Run test_a.py"), labels(scans))
    }

    @Test
    fun `an unchanged result tells no listener`() {
        val editor = editor()
        val scans = scans(editor)
        answer()
        var changes = 0
        scans.marks.onChanged { changes++ }

        replace(editor, TWO_KINDS)
        delays.pass()
        answer()

        assertEquals(2, scanned.size)
        assertEquals(0, changes)
    }

    @Test
    fun `a failing scan leaves the old marks and is logged once`() {
        val editor = editor()
        val scans = scans(editor)
        answer()
        failing = true

        LogCapture(PythonScans::class.java.name).use { log ->
            repeat(2) {
                replace(editor, "def test_$it(): pass\n")
                delays.pass()
                answer()
            }

            assertEquals(listOf(Level.WARNING), log.lines.map { it.first })
            assertEquals("broken", log.thrown.single().message)
        }
        assertEquals(listOf("Run Test test_a", "Run test_a.py"), labels(scans))
    }

    @Test
    fun `the scan goes by the pytest config above the file`() {
        dir.resolve("pytest.ini").writeText("[pytest]\npython_functions = check_\n")

        assertEquals(
            listOf(listOf("check_b")),
            scanFile(file, "def test_a(): pass\ndef check_b(): pass\n").map { it.names },
        )
    }
}
