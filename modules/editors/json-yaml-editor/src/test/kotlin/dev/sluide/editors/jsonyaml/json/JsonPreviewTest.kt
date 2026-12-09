package dev.sluide.editors.jsonyaml.json

import dev.sluide.editors.preview.LiveUpdate
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class JsonPreviewTest {
    private val file = Path.of("a.json")

    @Test
    fun `follows the text by morphing the page`() {
        assertEquals(LiveUpdate.MORPH, JsonPreview.liveUpdate)
    }

    @Test
    fun `builds the page the renderer makes with the folds it is given, on any thread`() {
        val text = """{"a": {"b": 1}}"""
        val built = JsonPreview.build(text, file, true, file, setOf("/a"))

        assertEquals(JsonRenderer.render(text, true, setOf("/a")), built.html)
        assertEquals(JsonPreview.build("[1]", file, true, file, null).frame, built.frame)
    }

    @Test
    fun `a text that does not parse is a problem, a valid one is not`() {
        assertNotNull(JsonPreview.build("{\"a\" 1}", file, false, file, null).problem)
        assertNull(JsonPreview.build("{\"a\": 1}", file, false, file, null).problem)
    }
}
