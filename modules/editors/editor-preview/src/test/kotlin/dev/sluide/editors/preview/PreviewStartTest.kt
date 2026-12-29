package dev.sluide.editors.preview

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** How a preview view starts: in its default mode, or source-only in Source with its rendering held (ADR 0220). */
class PreviewStartTest {
    @ParameterizedTest
    @EnumSource(PreviewMode::class)
    fun `a view the user opens starts in the preview's default mode and renders at once`(defaultMode: PreviewMode) {
        val start = PreviewStart(sourceOnly = false, defaultMode)

        assertEquals(defaultMode, start.mode)
        assertFalse(start.held)
        assertFalse(start.release(PreviewMode.SPLIT))
    }

    @ParameterizedTest
    @EnumSource(PreviewMode::class)
    fun `a source-only view starts in Source with its rendering held, whatever the preview's default`(
        defaultMode: PreviewMode,
    ) {
        val start = PreviewStart(sourceOnly = true, defaultMode)

        assertEquals(PreviewMode.SOURCE, start.mode)
        assertTrue(start.held)
    }

    @ParameterizedTest
    @EnumSource(PreviewMode::class, names = ["SPLIT", "PREVIEW"])
    fun `the first mode that shows the preview ends the hold, once`(shown: PreviewMode) {
        val start = PreviewStart(sourceOnly = true, PreviewMode.SPLIT)

        assertTrue(start.release(shown))

        assertFalse(start.held)
        assertFalse(start.release(shown))
    }

    @Test
    fun `Source keeps the hold`() {
        val start = PreviewStart(sourceOnly = true, PreviewMode.PREVIEW)

        assertFalse(start.release(PreviewMode.SOURCE))

        assertTrue(start.held)
    }
}
