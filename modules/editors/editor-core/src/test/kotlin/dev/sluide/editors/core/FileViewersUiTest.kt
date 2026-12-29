package dev.sluide.editors.core

import dev.sluide.editors.core.code.CodeView
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame

/**
 * [FileViewers.openSourceOnly] where the viewer has no view for an open the user did not ask for: the plain text view.
 * Needs a display: that view is a [CodeView], a control (the choice alone is FileViewersTest's).
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class FileViewersUiTest {
    @TempDir
    lateinit var dir: Path

    private val fallback = DefaultTextFileViewer()

    /** Opens `.remote` files, with no view for an open the user did not ask for. */
    private class NoSourceOnlyViewer : FileViewer {
        override fun canOpen(file: Path) = file.extension == "remote"

        override fun open(file: Path): FileView = error("not for an open the user did not ask for")

        override fun openSourceOnly(file: Path): FileView? = null
    }

    @Test
    fun `a text file whose viewer has no view for an open the user did not ask for opens as plain text`() {
        val viewer = NoSourceOnlyViewer()
        val file = dir.resolve("a.remote").apply { writeText("text") }

        val opened =
            WaitForAsyncUtils
                .asyncFx<Pair<FileViewer, FileView>?> {
                    FileViewers(listOf(viewer), fallback).openSourceOnly(viewer, file)
                }.get()

        val (shownBy, view) = assertNotNull(opened)

        assertSame(fallback, shownBy)
        assertIs<CodeView>(view)
        WaitForAsyncUtils.asyncFx { view.dispose() }.get()
    }
}
