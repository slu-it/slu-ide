package dev.sluide.testruns

import javafx.scene.control.ButtonBar
import javafx.scene.control.ButtonType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class TestRunDialogsTest {
    @Test
    fun `the answer without saving names one saved version, or several`() {
        assertEquals("Save and Test", saveAnswer("Test"))
        assertEquals("Test Saved Version", useSavedAnswer("Test", 1))
        assertEquals("Bench Saved Versions", useSavedAnswer("Bench", 2))
    }

    @Test
    fun `the unsaved question is titled Run Tests before tests and by its verb before anything else`() {
        assertEquals("Run Tests", unsavedTitle("Test"))
        assertEquals("Run", unsavedTitle("Run"))
    }

    @Test
    fun `the unsaved question's buttons answer save, use the saved versions, or cancel, as a dismissed dialog does`() {
        assertEquals(UnsavedAnswer.SAVE, unsavedAnswer(ButtonType("Save and Test", ButtonBar.ButtonData.OK_DONE)))
        assertEquals(
            UnsavedAnswer.USE_SAVED,
            unsavedAnswer(ButtonType("Test Saved Version", ButtonBar.ButtonData.OTHER)),
        )
        assertEquals(UnsavedAnswer.CANCEL, unsavedAnswer(ButtonType.CANCEL))
        assertEquals(UnsavedAnswer.CANCEL, unsavedAnswer(null))
    }

    @Test
    fun `only Stop and Run stops the running run, not Cancel or a dismissed dialog`() {
        assertTrue(stopAnswer(ButtonType("Stop and Run", ButtonBar.ButtonData.OK_DONE)))
        assertFalse(stopAnswer(ButtonType.CANCEL))
        assertFalse(stopAnswer(null))
    }
}
