package dev.sluide.editors.jsonyaml.yaml

import dev.sluide.editors.preview.LiveUpdate
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull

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

    private val file = Path.of("a.yaml")

    @Test
    fun `follows the text by morphing the page`() {
        assertEquals(LiveUpdate.MORPH, YamlPreview().liveUpdate)
    }

    @Test
    fun `builds the written page with the folds of its state, resolved with aliases expanded`() {
        val preview = YamlPreview()
        val text = "a: &x\n  k: 1\nb: *x\n"
        val written = preview.build(text, file, false, file, YamlPreview.State(false, setOf("/0/a")))
        val resolved = preview.build(text, file, false, file, YamlPreview.State(true, emptySet()))

        assertEquals(YamlRenderer.render(text, false, setOf("/0/a"), false), written.html)
        assertEquals(YamlRenderer.render(text, false, emptySet(), true), resolved.html)
        assertEquals(false, written.html == resolved.html)
    }

    @Test
    fun `a text that does not parse is a problem, a valid one is not`() {
        val preview = YamlPreview()
        assertNotNull(preview.build("a: [1\n", file, false, file, null).problem)
        assertNull(preview.build("a: 1\n", file, false, file, null).problem)
    }

    @Test
    fun `the snapshot keeps the folds of the written and the resolved page apart`() {
        val preview = YamlPreview()
        val resolved = preview.toggles.single().selected

        assertEquals(YamlPreview.State(false, emptySet()), preview.snapshot(emptySet()))
        // The written page shows with /0/a closed; then Resolved is on and the resolved page has nothing closed.
        preview.snapshot(setOf("/0/a"))
        resolved.set(true)
        assertEquals(YamlPreview.State(true, emptySet()), preview.snapshot(setOf("/0/a")))
        // Back to written: the folds of the written page are found again.
        resolved.set(false)
        assertEquals(YamlPreview.State(false, setOf("/0/a")), preview.snapshot(emptySet()))
    }
}
