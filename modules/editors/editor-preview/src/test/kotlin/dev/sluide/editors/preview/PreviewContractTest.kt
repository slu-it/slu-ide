package dev.sluide.editors.preview

import dev.sluide.editors.core.CoreHighlighters
import javafx.scene.web.WebEngine
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** What the preview base demands of a [Preview] and how it tells pages loaded from a string. */
class PreviewContractTest {
    @TempDir
    lateinit var dir: Path

    private fun text(name: String) = dir.resolve(name).apply { writeText("<x/>\n") }

    @Test
    fun `a view refuses a preview with incompatible features`() {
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

    /** A preview with the given features, which only `requireCompatible` looks at. */
    private fun featured(features: Set<String>) =
        object : Preview {
            override fun load(
                engine: WebEngine,
                file: Path,
                text: String,
                dark: Boolean,
                root: Path,
            ) = Unit

            override val offersScripts get() = "scripts" in features
            override val zooms get() = "zoom" in features
            override val hasOutline get() = "outline" in features
            override val folds get() = "folds" in features
            override val copiesFormatted get() = "copies" in features
            override val maximizesFigures get() = "maximizes" in features
        }

    @Test
    fun `features that share the toolbar or the page are refused with their reason, the others pass`() {
        val bothScripts = "A preview cannot both offer scripts and zoom"
        val outline = "A preview with an outline cannot offer scripts or zoom"
        val folds = "A preview that folds cannot offer scripts, zoom or have an outline"
        val copies = "A preview that copies its text formatted must fold"
        val maximizes = "A preview that zooms its image or diagram in the page cannot maximize figures"
        val refused =
            mapOf(
                setOf("scripts", "zoom") to bothScripts,
                setOf("outline", "scripts") to outline,
                setOf("outline", "zoom") to outline,
                setOf("folds", "scripts") to folds,
                setOf("folds", "zoom") to folds,
                setOf("folds", "outline") to folds,
                setOf("copies") to copies,
                setOf("copies", "zoom") to copies,
                setOf("maximizes", "zoom") to maximizes,
            )
        for ((features, reason) in refused) {
            val failure =
                assertFailsWith<IllegalArgumentException>("$features") { featured(features).requireCompatible() }
            assertEquals(reason, failure.message, "$features")
        }
        for (features in listOf(
            emptySet(),
            setOf("scripts"),
            setOf("zoom"),
            setOf("outline"),
            setOf("folds"),
            setOf("folds", "copies"),
            setOf("maximizes", "outline"),
            setOf("maximizes", "scripts"),
        )) {
            featured(features).requireCompatible()
        }
    }

    @Test
    fun `a preview does not jump to the source by default`() {
        assertFalse(featured(emptySet()).jumpsToSource)
    }

    @Test
    fun `pages loaded from a string have no location of their own`() {
        assertEquals(
            listOf(true, true, true, false, false),
            listOf(null, "", "about:blank", "file:///tmp/a.html", "http://127.0.0.1:1/").map(::isPageFromString),
        )
    }
}
