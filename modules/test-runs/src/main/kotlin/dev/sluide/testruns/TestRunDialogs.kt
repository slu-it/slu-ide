package dev.sluide.testruns

import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonBar
import javafx.scene.control.ButtonType
import javafx.stage.Window

/** The answer that saves the unsaved files and runs: "Save and Test". */
internal fun saveAnswer(verb: String): String = "Save and $verb"

/** The answer that runs without saving: "Test Saved Version" for one unsaved file, "Test Saved Versions" for more. */
internal fun useSavedAnswer(
    verb: String,
    files: Int,
): String = if (files == 1) "$verb Saved Version" else "$verb Saved Versions"

/** The title of the unsaved question before a run of [verb]: "Run Tests" before tests, the verb otherwise ("Run"). */
internal fun unsavedTitle(verb: String): String = if (verb == "Test") "Run Tests" else verb

/**
 * The question about [files] unsaved files before a run, owned by [owner] (`docs/ui-conventions.md`, "Dialogs and
 * questions"): [saveAnswer], [useSavedAnswer] or Cancel, the default; [unsavedAnswer] reads its result.
 */
internal fun unsavedAlert(
    question: String,
    verb: String,
    files: Int,
    owner: Window?,
): Alert =
    question(
        question,
        owner,
        unsavedTitle(verb),
        ButtonType(saveAnswer(verb), ButtonBar.ButtonData.OK_DONE),
        ButtonType(useSavedAnswer(verb, files), ButtonBar.ButtonData.OTHER),
    )

/** What the [result] of an [unsavedAlert] answers; a dismissed dialog (`null`) counts as Cancel. */
internal fun unsavedAnswer(result: ButtonType?): UnsavedAnswer =
    when (result?.buttonData) {
        ButtonBar.ButtonData.OK_DONE -> UnsavedAnswer.SAVE
        ButtonBar.ButtonData.OTHER -> UnsavedAnswer.USE_SAVED
        else -> UnsavedAnswer.CANCEL
    }

/**
 * The question before a run stops the running one, owned by [owner]: "Stop and Run" stops it. Stopping kills a process,
 * so Cancel is the default button and has the focus (`docs/safety.md`, as the Cargo view's `stopAlert`); [stopAnswer]
 * reads its result.
 */
internal fun stopAlert(
    question: String,
    owner: Window?,
): Alert = question(question, owner, "Run Tests", ButtonType("Stop and Run", ButtonBar.ButtonData.OK_DONE))

/** Whether the [result] of a [stopAlert] stops the running run; a dismissed dialog (`null`) does not. */
internal fun stopAnswer(result: ButtonType?): Boolean = result?.buttonData == ButtonBar.ButtonData.OK_DONE

private fun question(
    text: String,
    owner: Window?,
    dialogTitle: String,
    vararg answers: ButtonType,
): Alert =
    Alert(Alert.AlertType.CONFIRMATION, text, *answers, ButtonType.CANCEL).apply {
        initOwner(owner)
        title = dialogTitle
        headerText = null
        for (answer in answers) (dialogPane.lookupButton(answer) as Button).isDefaultButton = false
        // The dialog focuses its default button once shown.
        (dialogPane.lookupButton(ButtonType.CANCEL) as Button).isDefaultButton = true
    }
