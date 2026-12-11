package dev.sluide.editors.preview

import javafx.scene.Node
import javafx.scene.layout.Pane
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PreviewViewPaneTest {
    @Test
    fun `the pane holds the center, has the preview style class and its stylesheet`() {
        val center: Node = Pane()

        val pane = previewViewPane(center)

        assertSame(center, pane.center)
        assertEquals(listOf("preview-view"), pane.styleClass.filter { it == "preview-view" })
        assertTrue(pane.stylesheets.single().endsWith("/dev/sluide/editors/preview/preview-view.css"))
    }
}
