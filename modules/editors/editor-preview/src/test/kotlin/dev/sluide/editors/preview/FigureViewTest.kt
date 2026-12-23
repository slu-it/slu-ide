package dev.sluide.editors.preview

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals

/** What the maximized view says without a scene. */
internal class FigureViewTest {
    @ParameterizedTest
    @CsvSource(
        "DRAWING, 'Does not parse, showing the last drawing'",
        "BITMAP, 'Not found, showing the last image'",
        "SVG_IMAGE, 'Showing the last version'",
    )
    fun `the message of a figure that is no longer drawn fits what shows`(
        kind: FigureKind,
        message: String,
    ) = assertEquals(message, keptMessage(kind))
}
