package dev.sluide.editors.table

import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.LiveUpdate
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewFileViewer
import dev.sluide.editors.preview.loadPage
import dev.sluide.textediting.CommentSyntax
import javafx.scene.web.WebEngine
import org.springframework.stereotype.Component
import java.nio.file.Path
import kotlin.io.path.extension

/** Shows CSV and TSV files (`.csv`, `.tsv`) as text beside a sortable, searchable table ([CsvRenderer]). */
@Component
class CsvFileViewer :
    PreviewFileViewer(setOf("csv", "tsv"), SyntaxHighlighter { emptyList() }, CsvPreview, CommentSyntax.NONE)

/** The rows as a table, scrolling with the source. */
internal object CsvPreview : Preview {
    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ) = engine.loadPage(build(text, file, dark, root, TableState.read(engine)).html)

    override val liveUpdate get() = LiveUpdate.RELOAD

    override fun prepare(engine: WebEngine): Any? = TableState.read(engine)

    override fun build(
        text: String,
        file: Path,
        dark: Boolean,
        root: Path,
        state: Any?,
    ): BuiltPage =
        tablePage(
            CsvRenderer.render(
                text,
                CsvRenderer.delimiter(file.extension, text),
                dark,
                state = (state as TableState?) ?: TableState(),
            ),
            "csv",
        )

    override val syncsScroll get() = true
}
