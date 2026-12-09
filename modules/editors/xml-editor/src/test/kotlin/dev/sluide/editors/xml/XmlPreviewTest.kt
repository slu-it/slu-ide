package dev.sluide.editors.xml

import dev.sluide.editors.preview.LiveUpdate
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class XmlPreviewTest {
    private val file = Path.of("a.xml")

    @Test
    fun `follows the text by morphing the page`() {
        assertEquals(LiveUpdate.MORPH, XmlPreview.liveUpdate)
    }

    @Test
    fun `builds the page the renderer makes with the folds it is given, on any thread`() {
        val text = "<a><b><c/></b></a>"
        val built = XmlPreview.build(text, file, true, file, setOf("/a[1]"))

        assertEquals(XmlRenderer.render(text, true, setOf("/a[1]")), built.html)
        assertEquals(XmlPreview.build("<x/>", file, true, file, null).frame, built.frame)
    }

    @Test
    fun `a text that does not parse is a problem, a valid one is not`() {
        assertNotNull(XmlPreview.build("<a><b></a>", file, false, file, null).problem)
        assertNull(XmlPreview.build("<a/>", file, false, file, null).problem)
    }
}
