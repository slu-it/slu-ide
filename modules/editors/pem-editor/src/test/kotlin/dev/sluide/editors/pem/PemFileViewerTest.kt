package dev.sluide.editors.pem

import dev.sluide.editors.preview.PreviewMode
import dev.sluide.textediting.CommentSyntax
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Which files the PEM viewer accepts. */
class PemFileViewerTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `PEM details open certificates and keys holding PEM text`() {
        val viewer = PemFileViewer()
        val pem = "Bag Attributes: x\n-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----\n"
        val names = listOf("cert.pem", "site.CRT", "ca.cer", "tls.key", "cert.txt", "cert.der")
        val opened = names.filter { viewer.canOpen(dir.resolve(it).apply { writeText(pem) }) }

        assertEquals(listOf("cert.pem", "site.CRT", "ca.cer", "tls.key"), opened)
        assertFalse(viewer.canOpen(dir.resolve("raw.key").apply { writeText("not a PEM key\n") }), "plain text")
        val der = dir.resolve("binary.cer").apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x00, 0x01)) }
        assertFalse(viewer.canOpen(der), "DER")
        assertEquals(PreviewMode.PREVIEW, PemPreview.defaultMode)
        assertEquals(CommentSyntax.NONE, viewer.comment)
    }
}
