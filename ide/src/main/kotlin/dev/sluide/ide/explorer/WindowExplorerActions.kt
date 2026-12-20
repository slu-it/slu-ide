package dev.sluide.ide.explorer

import dev.sluide.converting.Converting
import dev.sluide.editors.area.EditorArea
import dev.sluide.editors.core.EditableFileView
import dev.sluide.editors.core.FileViewers
import dev.sluide.fileexplorer.FileExplorerView
import dev.sluide.fileexplorer.FolderAction
import dev.sluide.fileexplorer.FolderActionResult
import dev.sluide.git.GitFileComparison
import dev.sluide.git.GitStatusService
import dev.sluide.httpclient.HttpClientSetup
import dev.sluide.ide.clipboard.ClipboardTextTypes
import dev.sluide.ide.compare.WindowFileComparison
import dev.sluide.ide.conversions.WindowConversions
import dev.sluide.ide.files.TextToolLabels
import dev.sluide.ide.files.UnsavedChoice
import dev.sluide.ide.files.WindowTextFileActions
import dev.sluide.ide.git.showGitStatus
import dev.sluide.ide.logging.currentLogFolder
import dev.sluide.ide.scratches.WindowScratches
import dev.sluide.ide.scripts.WindowScriptRuns
import dev.sluide.ide.tests.WindowTestRuns
import dev.sluide.ide.tools.WindowTools
import dev.sluide.speech.ReadAloud
import dev.sluide.translation.Translate
import javafx.stage.Stage
import java.net.URI
import java.nio.file.Path

/**
 * What the window plugs into its file explorer: the context-menu actions of folders and files (Run, Read Aloud,
 * Translate, Compare Files, Convert to, Open in Terminal, the HTTP client setup) and the git status markers with the
 * refresh on file changes. The dialogs and the window's callbacks come in as lambdas, which read the window's
 * replaceable members at call time.
 */
internal class WindowExplorerActions(
    private val fileExplorer: FileExplorerView,
    private val editorArea: EditorArea,
    private val gitStatus: GitStatusService,
    converting: Converting,
    private val clipboardTextTypes: ClipboardTextTypes,
    readAloud: ReadAloud,
    translate: Translate,
    fileViewers: FileViewers,
    gitFileComparison: GitFileComparison,
    private val scratches: WindowScratches,
    private val tools: WindowTools,
    private val testRuns: WindowTestRuns,
    projectFolder: () -> Path?,
    private val openWebPage: (URI) -> Unit,
    askUnsavedChoice: (TextToolLabels, Path) -> UnsavedChoice,
    askToOverwrite: (Path) -> Boolean,
    askToConvertSaved: (Path) -> Boolean,
    showConversionNotes: (String) -> Unit,
) {
    /** The explorer's Run for files their view can run, e.g. shell scripts (ADR 0089). */
    private val scriptRuns = WindowScriptRuns(fileViewers::viewerFor, { editorArea.open(it) }, editorArea::viewOf)

    /** The explorer's Read Aloud and Translate for `.txt` and `.md` files (ADR 0124, ADR 0126). */
    private val textFileActions =
        WindowTextFileActions(
            readAloud,
            translate,
            { (editorArea.viewOf(it) as? EditableFileView)?.dirty?.get() == true },
            { editorArea.save(it) },
            askUnsavedChoice,
            { editorArea.showError(it) },
        )

    /** Compare Files of the explorer: two files side by side in a read-only tab (ADR 0113). */
    private val comparisons =
        WindowFileComparison(
            editorArea,
            fileViewers,
            gitFileComparison,
            projectFolder = projectFolder,
            // The editor area's hook shows the message on this window's stage, set in show.
            showError = { editorArea.showError(it) },
        )

    /** Convert to of the explorer: a data file converted beside itself, shown and opened (ADR 0115). */
    private val conversions =
        WindowConversions(
            targets = converting::conversionTargets,
            convert = converting::convertFile,
            reveal = { fileExplorer.reveal(it) },
            open = { editorArea.open(it) },
            askToOverwrite = askToOverwrite,
            hasUnsavedChanges = { editorArea.dirtyUnder(it).isNotEmpty() },
            askToConvertSaved = askToConvertSaved,
            showError = { editorArea.showError(it) },
            showNotes = showConversionNotes,
        )

    /** Sets the explorer's callbacks and menu actions for the window shown on [stage]. */
    fun wire(stage: Stage) {
        // A folder's context menu creates the files to start with the HTTP client there (ADR 0056).
        fileExplorer.folderActions =
            listOf(
                FolderAction("New HTTP Client Setup") { folder ->
                    HttpClientSetup.create(folder).let { FolderActionResult(it.example, it.note) }
                },
                // Rust tests of a folder in a Cargo package or workspace, shown in the Tests tab (ADR 0217).
                testRuns.folderAction,
            )
        // Paste Text names the type of the text with Converting's data formats too (ADR 0187, ADR 0188).
        fileExplorer.textTypes = clipboardTextTypes.detector
        // A file's context menu opens it in the default app, runs it where its view can (ADR 0089), runs a Rust file's
        // tests (ADR 0217), reads text aloud.
        fileExplorer.fileActions =
            listOf(textFileActions.defaultApp { openWebPage(it) }, scriptRuns.action, testRuns.fileAction) +
            textFileActions.actions
        // A context menu's Open in Terminal opens a terminal tab in the folder (ADR 0093).
        fileExplorer.openInTerminal = { tools.openTerminal(stage, it) }
        // A context menu's Compare Files shows the two files side by side (ADR 0113).
        fileExplorer.compareFiles = comparisons::compare
        // A context menu's Convert to writes a data file in another format beside it (ADR 0115).
        fileExplorer.conversionTargets = conversions::targetNames
        fileExplorer.convertFile = conversions::convert
        // Git status markers, if git is installed and the folder is a repository (ADR 0013).
        fileExplorer.showGitStatus(gitStatus.snapshot::get)
        // Not for the log file growing inside the folder: the status's own log lines would trigger the next refresh.
        // Nor for scratch files, which are normally in no repository (ADR 0066).
        fileExplorer.onFilesChanged = { changed ->
            if (!currentLogFolder.onlyLogFiles(changed) && !scratches.onlyScratches(changed)) gitStatus.refresh()
        }
    }

    fun dispose() {
        comparisons.dispose()
        conversions.dispose()
    }
}
