package dev.sluide.previews.preview

import dev.sluide.previews.TestFences
import dev.sluide.previews.TestHighlighters
import dev.sluide.previews.markdown.MarkdownFileViewer
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which files the preview viewers of this module accept. */
class PreviewFileViewersTest {
    @Test
    fun `which previews have an export`() {
        assertEquals(
            listOf("HTML"),
            MarkdownFileViewer(TestHighlighters.registry, TestFences.registry).newPreview().exports.map { it.label },
        )
    }
}
