package dev.sluide.editors.preview

import dev.sluide.editors.core.CoreHighlighters
import javafx.scene.web.WebEngine
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** What the preview base demands of a [Preview] and how it tells pages loaded from a string. */
class PreviewContractTest {
    @TempDir
    lateinit var dir: Path

    private fun text(name: String) = dir.resolve(name).apply { writeText("<x/>\n") }

    @Test
    fun `a preview that folds cannot offer scripts, zoom or have an outline`() {
        fun folding(
            scripts: Boolean = false,
            zoom: Boolean = false,
            outline: Boolean = false,
        ) = object : Preview {
            override fun load(
                engine: WebEngine,
                file: Path,
                text: String,
                dark: Boolean,
                root: Path,
            ) = Unit

            override val folds get() = true
            override val offersScripts get() = scripts
            override val zooms get() = zoom
            override val hasOutline get() = outline
        }
        for (preview in listOf(folding(scripts = true), folding(zoom = true), folding(outline = true))) {
            assertFailsWith<IllegalArgumentException> {
                PreviewFileView(text("page.html"), CoreHighlighters.xml, preview)
            }
        }
    }

    @Test
    fun `a preview cannot both offer scripts and zoom`() {
        val both =
            object : Preview {
                override fun load(
                    engine: WebEngine,
                    file: Path,
                    text: String,
                    dark: Boolean,
                    root: Path,
                ) = Unit

                override val offersScripts get() = true
                override val zooms get() = true
            }
        assertFailsWith<IllegalArgumentException> { PreviewFileView(text("page.html"), CoreHighlighters.xml, both) }
    }

    @Test
    fun `a preview that copies its text formatted must fold`() {
        val copying =
            object : Preview {
                override fun load(
                    engine: WebEngine,
                    file: Path,
                    text: String,
                    dark: Boolean,
                    root: Path,
                ) = Unit

                override val copiesFormatted get() = true
            }
        assertFailsWith<IllegalArgumentException> {
            PreviewFileView(
                text("page.html"),
                CoreHighlighters.xml,
                copying,
            )
        }
    }

    @Test
    fun `pages loaded from a string have no location of their own`() {
        assertEquals(
            listOf(true, true, true, false, false),
            listOf(null, "", "about:blank", "file:///tmp/a.html", "http://127.0.0.1:1/").map(::isPageFromString),
        )
    }
}
