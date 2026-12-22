package dev.sluide.pythontests.editor

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private val TEXT =
    """
    class Test_cart:
        def test_add_item(self):
            pass

    if __name__ == "__main__":
        pass
    """.trimIndent()

/** What a Python editor gets: one ▶ column over its scanned runnables (the column is `RunGutter`'s), and menu items. */
class PythonTestsExtensionTest {
    @TempDir
    lateinit var dir: Path

    private val executor = HeldExecutor()
    private val answers = mutableListOf<() -> Unit>()
    private val delays = HeldDelays()
    private var applies = true
    private val runs = mutableListOf<String>()
    private val extension =
        PythonTestsExtension(
            { applies },
            { true },
            { runs += "file ${it.fileName}" },
            { path, runnable -> runs += "${path.fileName} ${runnable.kind} ${runnable.names}" },
            executor,
            { answers += it },
            delays.schedule,
        )

    private fun editor(name: String = "test_my_cart.py") = FakePythonEditor(dir.resolve(name), TEXT)

    private fun answer() {
        executor.runAll()
        while (answers.isNotEmpty()) answers.removeFirst()()
    }

    private fun labels(
        editor: FakePythonEditor,
        line: Int,
    ) = editor.menuAt(line).map { it.text }

    @Test
    fun `a runnable Python file gets one play column, a stub and another file nothing`() {
        val python = editor()
        val stub = editor("test_a.pyi")
        val rust = editor("lib.rs")

        assertNotNull(extension.extend(python))
        assertNull(extension.extend(stub))
        assertNull(extension.extend(rust))

        assertEquals(1, python.gutterColumns.size)
        assertEquals(1, python.stylesheets.size)
        assertEquals(0, stub.gutterColumns.size + rust.gutterColumns.size)
        assertEquals(emptyList(), stub.menuAt(0))
    }

    @Test
    fun `the items show the underscores of their names, parsed as no mnemonics`() {
        val editor = editor()
        extension.extend(editor)
        answer()

        val items = editor.menuAt(2)

        assertEquals(
            listOf("Run Test test_add_item", "Run Tests in Class Test_cart", RUN_TESTS_IN_FILE, "Run test_my_cart.py"),
            items.map { it.text },
        )
        assertEquals(List(4) { false }, items.map { it.isMnemonicParsing }, "JavaFX hides an underscore it parses")
        assertEquals(1, editor.gutterRefreshes, "the ▶ show")
    }

    @Test
    fun `the items run the test, the class, the file and main`() {
        val editor = editor()
        extension.extend(editor)
        answer()

        editor.menuAt(2).forEach { it.fire() }

        assertEquals(
            listOf(
                "test_my_cart.py TEST [Test_cart, test_add_item]",
                "test_my_cart.py CLASS [Test_cart]",
                "file test_my_cart.py",
                "test_my_cart.py MAIN []",
            ),
            runs,
        )
    }

    @Test
    fun `before the scan answers the menu offers the file, where the tests apply`() {
        val editor = editor()
        extension.extend(editor)

        assertEquals(listOf(RUN_TESTS_IN_FILE), labels(editor, 2))
        applies = false
        assertEquals(emptyList(), labels(editor, 2))
    }

    @Test
    fun `a file renamed away from Python offers nothing, one renamed back its items again`() {
        val editor = editor()
        extension.extend(editor)
        answer()

        editor.fileProperty.set(dir.resolve("notes.txt"))
        assertEquals(emptyList(), labels(editor, 2))
        editor.fileProperty.set(dir.resolve("test_back.py"))
        answer()

        assertEquals("Run test_back.py", labels(editor, 2).last())
    }

    @Test
    fun `the handle stops the scans and takes the stylesheet`() {
        val editor = editor()
        val handle = assertNotNull(extension.extend(editor))

        handle.close()
        answer()

        assertEquals(emptyList(), editor.stylesheets)
        assertEquals(0, editor.changeSubscribers)
        assertEquals(0, editor.gutterRefreshes)
    }
}
