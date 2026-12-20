package dev.sluide.rusttests.editor

import org.junit.jupiter.api.Test
import java.lang.ref.WeakReference
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * What a Rust editor gets: one ▶ column whose rows are made again only when a shown line's mark changed, and context
 * menu items over the recorded runnables of lib.rs (`runnables-files.jsonl` L255).
 */
class RustTestsExtensionTest {
    private val file = PROJECT.resolve("demo/src/lib.rs")
    private val editors = RustEditors()
    private var applies = true
    private val runs = mutableListOf<String>()
    private val extension =
        RustTestsExtension(
            editors,
            { applies },
            { runs += "file $it" },
            { path, runnable -> runs += "$path ${runnable.name}" },
        )

    private val lib = assertNotNull(runnablesOf(runnablesAnswer("runnables-files", 254)))

    /** lib.rs after 3 lines were inserted at line 1 (runnables-early L239): every mark 3 lines further down. */
    private val shifted = assertNotNull(runnablesOf(runnablesAnswer("runnables-early", 232)))

    private fun labels(
        editor: FakeRustEditor,
        line: Int,
    ) = editor.menuAt(line).map { it.text }

    @Test
    fun `a Rust editor gets one play column and the stylesheet, another editor and the root nothing`() {
        val rust = FakeRustEditor(file)
        val python = FakeRustEditor(PROJECT.resolve("a.py"))

        val handle = extension.extend(rust)
        assertNull(extension.extend(python))

        assertEquals(1, rust.gutterColumns.size)
        assertEquals(1, rust.stylesheets.size)
        assertEquals(0, python.gutterColumns.size)
        assertEquals(emptyList(), python.menuAt(0))
        assertNotNull(handle).close()
        assertEquals(emptyList(), rust.stylesheets)
        assertNull(extension.extend(FakeRustEditor(PROJECT.root)), "a path without a name, the root")
    }

    @Test
    fun `the rows are made again only when the mark of a shown line changed`() {
        val editor = FakeRustEditor(file).apply { shownLines = 0..20 }
        extension.extend(editor)
        val runnables = editors.of(editor)

        runnables.show(lib)
        assertEquals(1, editor.gutterRefreshes)
        runnables.show(lib)
        assertEquals(1, editor.gutterRefreshes, "the same marks")

        editor.shownLines = 85..99
        runnables.show(shifted)
        assertEquals(1, editor.gutterRefreshes, "no mark on the shown lines either way")

        editor.shownLines = 0..20
        runnables.show(lib)
        runnables.show(shifted)
        assertEquals(3, editor.gutterRefreshes, "moved down by three lines")
        runnables.show(emptyList())
        assertEquals(4, editor.gutterRefreshes, "no longer served")
    }

    @Test
    fun `the runnable comes first, Run Tests in File once, whether the runnables came first or the extension`() {
        val before = FakeRustEditor(file)
        editors.of(before).show(lib)
        extension.extend(before)
        val after = FakeRustEditor(file)
        extension.extend(after)
        editors.of(after).show(lib)

        assertEquals(listOf("Run Test it_works", RUN_TESTS_IN_FILE), labels(before, 30))
        assertEquals(listOf("Run Test it_works", RUN_TESTS_IN_FILE), labels(after, 30))
    }

    @Test
    fun `the items show the underscores of their names, parsed as no mnemonics`() {
        val editor = FakeRustEditor(file)
        extension.extend(editor)
        editors.of(editor).show(lib)

        val items = editor.menuAt(46)

        assertEquals(listOf("Run Test ignored_plain", RUN_TESTS_IN_FILE), items.map { it.text })
        assertEquals(listOf(false, false), items.map { it.isMnemonicParsing }, "JavaFX hides an underscore it parses")
    }

    @Test
    fun `a file rust-analyzer does not serve offers Run Tests in File only where it lies in a package`() {
        val editor = FakeRustEditor(file)
        extension.extend(editor)

        assertEquals(listOf(RUN_TESTS_IN_FILE), labels(editor, 30))
        applies = false
        assertEquals(emptyList(), labels(editor, 30))
    }

    @Test
    fun `a file renamed away from Rust offers nothing`() {
        val editor = FakeRustEditor(file)
        extension.extend(editor)
        editors.of(editor).show(lib)

        editor.fileProperty.set(PROJECT.resolve("demo/src/lib.txt"))

        assertEquals(emptyList(), labels(editor, 30))
    }

    @Test
    fun `the items run the runnable and the file's tests`() {
        val editor = FakeRustEditor(file)
        extension.extend(editor)
        editors.of(editor).show(lib)

        editor.menuAt(30).forEach { it.fire() }

        assertEquals(listOf("$file tests::it_works", "file $file"), runs)
    }

    @Test
    fun `the runnables of an editor are the same whoever asks first`() {
        val editor = FakeRustEditor(file)
        val first = editors.of(editor)

        assertEquals(first, editors.of(editor))
        assertEquals(false, first === editors.of(FakeRustEditor(Path.of("/other/lib.rs"))))
    }

    @Test
    fun `a disposed editor and its runnables are not kept by the window's map`() {
        val (editor, runnables) = disposedEditor()

        awaitCollected(editor, "the editor")
        // A WeakHashMap drops the entries of collected keys on its next use.
        editors.of(FakeRustEditor(file))
        awaitCollected(runnables, "its runnables")
    }

    @Test
    fun `the extension's handle stops the gutter following the marks`() {
        val editor = FakeRustEditor(file).apply { shownLines = 0..20 }
        val handle = assertNotNull(extension.extend(editor))

        handle.close()
        editors.of(editor).show(lib)

        assertEquals(0, editor.gutterRefreshes)
    }

    /** An editor extended, shown runnables and disposed (its extension's handle closed); weak references to both. */
    private fun disposedEditor(): Pair<WeakReference<FakeRustEditor>, WeakReference<EditorRunnables>> {
        val editor = FakeRustEditor(file)
        val handle = assertNotNull(extension.extend(editor))
        val runnables = editors.of(editor)
        runnables.show(lib)
        handle.close()
        return WeakReference(editor) to WeakReference(runnables)
    }

    private fun awaitCollected(
        reference: WeakReference<*>,
        what: String,
    ) {
        // Poll with a deadline: one System.gc() is only a request.
        val deadline = System.nanoTime() + 5_000_000_000
        while (reference.get() != null && System.nanoTime() < deadline) {
            System.gc()
            Thread.sleep(10)
        }
        assertNull(reference.get(), "$what still reachable")
    }
}
