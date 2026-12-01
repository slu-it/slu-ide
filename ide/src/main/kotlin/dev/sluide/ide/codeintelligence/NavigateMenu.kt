package dev.sluide.ide.codeintelligence

import dev.sluide.editors.intelligence.BACK_KEYS
import dev.sluide.editors.intelligence.CodeIntelligence
import dev.sluide.editors.intelligence.FILE_STRUCTURE_KEYS
import dev.sluide.editors.intelligence.FIND_USAGES_KEYS
import dev.sluide.editors.intelligence.FORWARD_KEYS
import dev.sluide.editors.intelligence.GO_TO_DEFINITION_KEYS
import dev.sluide.editors.intelligence.GO_TO_KEY_PATH_KEYS
import dev.sluide.editors.intelligence.GO_TO_SYMBOL_KEYS
import dev.sluide.editors.intelligence.NEXT_PROBLEM_KEYS
import dev.sluide.editors.intelligence.PREVIOUS_PROBLEM_KEYS
import dev.sluide.findinfiles.FIND_IN_FILES_KEYS
import dev.sluide.ide.find.FindInFilesEntry
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import javafx.scene.control.SeparatorMenuItem
import javafx.stage.Window

/**
 * The Navigate menu of [window] (ADR 0146, ADR 0149), after View: Back, Forward | Go to Definition, Find Usages, File
 * Structure, Go to Symbol…, Go to JSON/YAML Path… | Next Problem, Previous Problem | Find in Files…. All but the last
 * act on the window's code intelligence. Back and Forward follow the history; the next three act on the focused editor
 * with code intelligence (Go to Definition and Find Usages also on one with a symbol source, ADR 0201) and are
 * disabled, when the menu opens, without one or while its server cannot answer. Their keys are the editors' own
 * bindings, which consume the press, so the accelerators here run only where no such editor has the focus, and a press
 * acts once. Go to Symbol acts window-wide; it is disabled only while the menu shows without
 * a server to ask, so its accelerator always acts and says why when it cannot. Next and Previous Problem (ADR 0196) act
 * on the focused code editor that shows diagnostics, a language server's or a source's, and are disabled while the menu
 * shows without one. Their keys are every such editor's own bindings too; the items are enabled again when the menu
 * hides, as Go to Symbol is, so that the accelerators run where no editor binding took the key (they then do nothing).
 * Find in Files… (ADR 0177) opens [findInFiles] for the folder the focused explorer tree has selected, else the whole
 * window; it is disabled the same way, while the menu shows without a folder open. Go to JSON/YAML Path… (ADR 0197)
 * opens the field of the focused editor that has a key path source; it is disabled while the menu shows without one,
 * and enabled again when it hides, like Go to Symbol.
 */
internal fun navigateMenu(
    intelligence: CodeIntelligence,
    findInFiles: FindInFilesEntry,
    window: Window,
): Menu {
    val back =
        MenuItem("Back").apply {
            accelerator = BACK_KEYS
            disableProperty().bind(intelligence.history.canGoBack.not())
            setOnAction { intelligence.back() }
        }
    val forward =
        MenuItem("Forward").apply {
            accelerator = FORWARD_KEYS
            disableProperty().bind(intelligence.history.canGoForward.not())
            setOnAction { intelligence.forward() }
        }
    val definition =
        MenuItem("Go to Definition").apply {
            accelerator = GO_TO_DEFINITION_KEYS
            setOnAction { intelligence.goToDefinition() }
        }
    val usages =
        MenuItem("Find Usages").apply {
            accelerator = FIND_USAGES_KEYS
            setOnAction { intelligence.findUsages() }
        }
    val structure =
        MenuItem("File Structure").apply {
            accelerator = FILE_STRUCTURE_KEYS
            setOnAction { intelligence.fileStructure() }
        }
    val symbol =
        MenuItem("Go to Symbol…").apply {
            accelerator = GO_TO_SYMBOL_KEYS
            setOnAction { intelligence.goToSymbol(window) }
        }
    val keyPath =
        MenuItem("Go to JSON/YAML Path…").apply {
            accelerator = GO_TO_KEY_PATH_KEYS
            setOnAction { intelligence.goToKeyPath() }
        }
    val nextProblem =
        MenuItem("Next Problem").apply {
            accelerator = NEXT_PROBLEM_KEYS
            setOnAction { intelligence.nextProblem() }
        }
    val previousProblem =
        MenuItem("Previous Problem").apply {
            accelerator = PREVIOUS_PROBLEM_KEYS
            setOnAction { intelligence.previousProblem() }
        }
    val find =
        MenuItem("Find in Files…").apply {
            accelerator = FIND_IN_FILES_KEYS
            setOnAction { findInFiles.open(window) }
        }
    val items =
        arrayOf(
            back,
            forward,
            SeparatorMenuItem(),
            definition,
            usages,
            structure,
            symbol,
            keyPath,
            SeparatorMenuItem(),
            nextProblem,
            previousProblem,
            SeparatorMenuItem(),
            find,
        )
    return Menu("Navigate", null, *items).apply {
        // The focus and the servers' states are read when the menu opens.
        setOnShowing {
            definition.isDisable = intelligence.definitionBlocker() != null
            usages.isDisable = intelligence.usagesBlocker() != null
            structure.isDisable = intelligence.fileStructureBlocker() != null
            symbol.isDisable = intelligence.goToSymbolBlocker() != null
            keyPath.isDisable = intelligence.goToKeyPathBlocker() != null
            val noProblems = intelligence.problemBlocker() != null
            nextProblem.isDisable = noProblems
            previousProblem.isDisable = noProblems
            find.isDisable = findInFiles.blocker() != null
        }
        setOnHidden {
            symbol.isDisable = false
            keyPath.isDisable = false
            nextProblem.isDisable = false
            previousProblem.isDisable = false
            find.isDisable = false
        }
    }
}
