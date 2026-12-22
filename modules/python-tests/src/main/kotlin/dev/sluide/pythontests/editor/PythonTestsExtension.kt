package dev.sluide.pythontests.editor

import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.pythoncommon.isRunnablePython
import dev.sluide.pythontests.PythonRunnable
import dev.sluide.testruns.editor.RunGutter
import dev.sluide.testruns.editor.fxDelay
import javafx.application.Platform
import javafx.scene.control.MenuItem
import java.nio.file.Path
import java.util.concurrent.ExecutorService
import kotlin.time.Duration

/**
 * What a Python editor gets for its tests (ADR 0218), with or without a language server: the ▶ column ([RunGutter])
 * over what [PythonScans] finds, and the context menu's items ([runChoices]). It takes `.py` and `.pyw` files; FX
 * thread.
 */
internal class PythonTestsExtension(
    /** Whether tests of a file can be run: its tests and classes show, and "Run Tests in File". */
    private val appliesTo: (Path) -> Boolean,
    /** Whether a file can be run as a script: its main block shows. */
    private val runsScript: (Path) -> Boolean,
    /** Runs the tests of a file. */
    private val runFile: (Path) -> Unit,
    /** Runs a runnable of a file. */
    private val runRunnable: (Path, PythonRunnable) -> Unit,
    /** Where the window's editors are scanned; its shutdown ends the scans. */
    private val executor: ExecutorService,
    private val onFx: (() -> Unit) -> Unit = { Platform.runLater(it) },
    private val schedule: (Duration, () -> Unit) -> AutoCloseable = ::fxDelay,
) : CodeEditorExtension {
    override fun extend(editor: ExtensibleCodeEditor): AutoCloseable? {
        if (!isRunnablePython(editor.file.value)) return null
        val scans = PythonScans(editor, appliesTo, runsScript, executor, onFx, schedule)
        val gutter =
            RunGutter(editor, scans.marks, PythonMark::label) { file, mark -> runRunnable(file, mark.runnable) }
        // The menu provider stays with the editor (its items cannot be removed); it offers nothing once not Python.
        editor.addContextMenuItems { target -> menuItems(editor, scans, target) }
        return AutoCloseable {
            scans.close()
            gutter.close()
        }
    }

    /** The items of the menu opened at [target] in [editor]. */
    private fun menuItems(
        editor: ExtensibleCodeEditor,
        scans: PythonScans,
        target: EditorMenuTarget,
    ): List<MenuItem> {
        val file = editor.file.value
        if (!isRunnablePython(file)) return emptyList()
        return runChoices(scans.runnables, target.line, "${file.fileName}", appliesTo(file)).map { choice ->
            when (choice) {
                is PythonChoice.Runnable -> {
                    MenuItem(choice.mark.label).apply { setOnAction { runRunnable(file, choice.mark.runnable) } }
                }

                PythonChoice.File -> {
                    MenuItem(RUN_TESTS_IN_FILE).apply { setOnAction { runFile(file) } }
                }
            }.apply {
                // Names hold underscores (test_add), which JavaFX would take for a mnemonic and hide.
                isMnemonicParsing = false
            }
        }
    }
}
