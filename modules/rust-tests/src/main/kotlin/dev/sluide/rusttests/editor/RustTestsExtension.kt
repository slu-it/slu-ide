package dev.sluide.rusttests.editor

import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.rusttests.RustRunnable
import javafx.scene.control.MenuItem
import java.nio.file.Path

/** The stylesheet of the ▶ (its colour in both themes). */
private val CSS: String =
    checkNotNull(RustTestsExtension::class.java.getResource("rust-tests.css")) { "rust-tests.css is missing" }
        .toExternalForm()

/** Whether [file] is a Rust source, as rust-analyzer's spec takes them. */
internal fun isRustSource(file: Path): Boolean =
    file.fileName
        ?.toString()
        .orEmpty()
        .endsWith(".rs", ignoreCase = true)

/**
 * What a Rust editor gets for its tests (ADR 0217): the ▶ column ([RunnablesGutter]) and the context menu's items, the
 * runnable of the clicked line first, then "Run Tests in File" if [appliesTo] the file. Both read the editor's
 * [EditorRunnables] in [editors], which its binding's feature fills, whichever came first. FX thread.
 */
internal class RustTestsExtension(
    private val editors: RustEditors,
    /** Whether "Run Tests in File" is offered for a file: it lies in a Cargo package (`RustTests.appliesTo`). */
    private val appliesTo: (Path) -> Boolean,
    /** Runs the tests of a file. */
    private val runFile: (Path) -> Unit,
    /** Runs a runnable of a file. */
    private val runRunnable: (Path, RustRunnable) -> Unit,
) : CodeEditorExtension {
    override fun extend(editor: ExtensibleCodeEditor): AutoCloseable? {
        if (!isRustSource(editor.file.value)) return null
        val runnables = editors.of(editor)
        val gutter = RunnablesGutter(editor, runnables, runRunnable)
        // The menu provider stays with the editor (its items cannot be removed); it offers nothing once not Rust.
        editor.addContextMenuItems { target -> menuItems(editor, runnables, target) }
        val stylesheet = editor.addStylesheet(CSS)
        return AutoCloseable {
            gutter.close()
            stylesheet.close()
        }
    }

    /** The items of the menu opened at [target] in [editor]. */
    private fun menuItems(
        editor: ExtensibleCodeEditor,
        runnables: EditorRunnables,
        target: EditorMenuTarget,
    ): List<MenuItem> {
        val file = editor.file.value
        if (!isRustSource(file)) return emptyList()
        return runChoices(runnables.runnables, target.line, appliesTo(file)).map { choice ->
            when (choice) {
                is RunChoice.Runnable -> {
                    MenuItem(runLabel(choice.runnable)).apply { setOnAction { runRunnable(file, choice.runnable) } }
                }

                RunChoice.File -> {
                    MenuItem(RUN_TESTS_IN_FILE).apply { setOnAction { runFile(file) } }
                }
            }.apply {
                // Names hold underscores (ignored_plain), which JavaFX would take for a mnemonic and hide.
                isMnemonicParsing = false
            }
        }
    }
}
