package dev.sluide.editors.table

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.LiveUpdate
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewFileViewer
import dev.sluide.editors.preview.loadPage
import dev.sluide.textediting.CommentSyntax
import javafx.scene.web.WebEngine
import org.springframework.stereotype.Component
import java.nio.file.Path

/**
 * Shows cookie jars (`.cookies`, IntelliJ's `http-client.cookies`) as text beside a sortable, searchable table ([CookiesPreview]).
 */
@Component
class CookiesFileViewer :
    PreviewFileViewer(setOf("cookies"), CoreHighlighters.cookies, CookiesPreview, CommentSyntax.NONE)

/**
 * The cookies as a table ([CsvRenderer]), scrolling with the source: tab-separated, the first line
 * (`# domain path name value date`) as header without its `# `. Quotes are part of the values.
 */
internal object CookiesPreview : Preview {
    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ) = engine.loadPage(render(text, dark, TableState.read(engine)))

    override val liveUpdate get() = LiveUpdate.RELOAD

    override fun prepare(engine: WebEngine): Any? = TableState.read(engine)

    override fun build(
        text: String,
        file: Path,
        dark: Boolean,
        root: Path,
        state: Any?,
    ): BuiltPage = tablePage(render(text, dark, (state as TableState?) ?: TableState()), "cookies")

    fun render(
        text: String,
        dark: Boolean,
        state: TableState = TableState(),
    ): String =
        CsvRenderer.render(
            text.replaceFirst(headerMark, ""),
            '\t',
            dark,
            quotes = false,
            fixedHeader = true,
            state = state,
        )

    /** The `# ` before the header's first column; the line stays, so rows keep their source lines. */
    private val headerMark = Regex("^\uFEFF?# *")

    override val syncsScroll get() = true
}
