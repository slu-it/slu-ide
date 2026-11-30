package dev.sluide.resourcemonitor.ui

import javafx.geometry.Dimension2D
import javafx.geometry.Rectangle2D
import javafx.scene.control.ButtonBar
import javafx.scene.control.ButtonType
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The window's decisions that need no scene. */
class ResourceMonitorWindowTest {
    @Test
    fun `only Stop confirms the stop question, Cancel and a dismissed dialog do not`() {
        assertTrue(stopConfirmed(Optional.of(ButtonType("Stop", ButtonBar.ButtonData.OK_DONE))))
        assertFalse(stopConfirmed(Optional.of(ButtonType.CANCEL)))
        assertFalse(stopConfirmed(Optional.empty()))
    }

    @ParameterizedTest
    @CsvSource(
        "1920, 1080, 1100, 800",
        "1280, 720, 1100, 648",
        "1000, 700, 900, 630",
    )
    fun `the window opens at 1100x800, at most 90 percent of the screen`(
        screenWidth: Double,
        screenHeight: Double,
        width: Double,
        height: Double,
    ) {
        assertEquals(Dimension2D(width, height), defaultSize(Rectangle2D(0.0, 25.0, screenWidth, screenHeight)))
    }
}
