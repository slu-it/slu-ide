package dev.sluide.httpclient

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.DefaultTextFileViewer
import dev.sluide.editors.core.ExtensionFileViewer
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.FileViewers
import dev.sluide.editors.core.SourceFileViewer
import dev.sluide.httpclient.env.EnvironmentFiles
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HttpEnvironmentFileViewerTest {
    @TempDir
    lateinit var dir: Path

    private val viewer = HttpEnvironmentFileViewer()

    /** A viewer of other JSON files showing them as text, like the JSON preview of the previews. */
    private class JsonViewer :
        ExtensionFileViewer,
        SourceFileViewer {
        override val fileExtensions = setOf("json")
        override val sourceHighlighter = CoreHighlighters.json

        override fun canOpen(file: Path) = file.extension.lowercase() in fileExtensions

        override fun open(file: Path): FileView = error("not needed")
    }

    @Test
    fun `claims exact names only, shows the source as JSON and cannot open a path without a name`() {
        assertEquals(setOf(EnvironmentFiles.PUBLIC, EnvironmentFiles.PRIVATE), viewer.fileNames)
        assertEquals(emptyList(), viewer.fileNamePatterns)
        assertEquals(emptyList(), viewer.weakFileNamePatterns)
        assertSame(CoreHighlighters.json, viewer.sourceHighlighter)
        assertFalse(viewer.canOpen(Path.of("/")))
    }

    @Test
    fun `opens the environment files by name, not other json files`() {
        val publicFile = dir.resolve(EnvironmentFiles.PUBLIC).apply { writeText("{}") }
        val privateFile = dir.resolve(EnvironmentFiles.PRIVATE).apply { writeText("{}") }
        val upper = dir.resolve("upper").apply { toFile().mkdir() }.resolve("HTTP-Client.Env.JSON")
        upper.writeText("{}")
        val other = dir.resolve("other.json").apply { writeText("{}") }
        val binary = dir.resolve("bin").apply { toFile().mkdir() }.resolve("http-client.env.json")
        binary.writeBytes(byteArrayOf(0, 1, 2))
        val json = JsonViewer()
        val viewers = FileViewers(listOf(json, viewer), DefaultTextFileViewer())

        assertTrue(viewer.canOpen(publicFile))
        assertTrue(viewer.canOpen(upper))
        assertFalse(viewer.canOpen(other))
        assertFalse(viewer.canOpen(binary))
        assertSame(viewer, viewers.viewerFor(publicFile))
        assertSame(viewer, viewers.viewerFor(privateFile))
        assertSame(json, viewers.viewerFor(other))
        assertTrue(viewers.showsDiffs(viewer))
    }
}
