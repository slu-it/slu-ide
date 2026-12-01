package dev.sluide.editors.jsonyaml.yaml

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame

class YamlPreviewTest {
    @Test
    fun `toggling Resolved renders the view again while it is attached, not after it was detached`() {
        val preview = YamlPreview()
        var renders = 0
        preview.attach({ renders++ }) { null }
        val resolved = preview.toggles.single().selected

        resolved.set(true)
        resolved.set(false)
        assertEquals(2, renders)

        preview.detach()
        resolved.set(true)
        assertEquals(2, renders)
    }

    @Test
    fun `each preview has a toggle of its own, off`() {
        val first = YamlPreview().toggles.single().selected
        val second = YamlPreview().toggles.single().selected

        assertNotSame(first, second)
        assertEquals(false, first.get())
    }
}
