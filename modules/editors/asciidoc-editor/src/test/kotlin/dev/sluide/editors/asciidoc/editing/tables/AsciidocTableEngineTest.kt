package dev.sluide.editors.asciidoc.editing.tables

import dev.sluide.editors.asciidoc.engine.page
import dev.sluide.editors.asciidoc.engine.startedEngine
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.unmark
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.nio.file.Path
import java.util.stream.Stream
import kotlin.test.assertEquals

/**
 * The tables the edits write are tables for the real engine: the rows and columns the edit meant, the header in
 * `thead` (the normalised form is a cell per line, which has no implicit header, so the header needs its option).
 */
class AsciidocTableEngineTest {
    @TempDir
    lateinit var root: Path

    private val engine by lazy { startedEngine() }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    fun `a normalised table converts to the expected rows and columns with the header in thead`(
        name: String,
        marked: String,
        action: (String, Int) -> TextChange?,
        rows: Int,
        columns: Int,
        headerRows: Int,
    ) {
        val (text, selection) = unmark(marked)
        val change = checkNotNull(action(text, selection.end)) { "$name changed nothing" }
        val written =
            StringBuilder(
                text,
            ).apply { change.edits.forEach { replace(it.start, it.end, it.text) } }.toString()

        val result = engine.convert(written, root.resolve("main.adoc"), root)

        val table = page(result).select("table")
        assertEquals(1, table.size, result.body)
        assertEquals(rows, table.select("tr").size, "rows in ${result.body}")
        assertEquals(headerRows, table.select("thead tr").size, "header rows in ${result.body}")
        assertEquals(List(rows) { columns }, table.select("tr").map { it.select("th, td").size }, result.body)
    }

    companion object {
        private const val PLAIN = "[cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|==="
        private const val HEADER = "[%header,cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|==="
        private const val IMPLICIT = "|===\n| a‸ | b\n\n| c | d\n|==="

        private fun case(
            name: String,
            marked: String,
            rows: Int,
            columns: Int,
            headerRows: Int,
            action: (String, Int) -> TextChange?,
        ): Arguments = Arguments.of(name, marked, action, rows, columns, headerRows)

        @JvmStatic
        fun cases(): Stream<Arguments> =
            Stream.of(
                case("Insert Row Below", PLAIN, 3, 2, 0) { t, c -> insertRow(t, c, above = false) },
                case("Insert Row Below the header", HEADER, 3, 2, 1) { t, c -> insertRow(t, c, above = false) },
                case("Insert Column Right", HEADER, 2, 3, 1) { t, c -> insertColumn(t, c, left = false) },
                case("Insert Column of a table with an implicit header", IMPLICIT, 2, 3, 1) { t, c ->
                    insertColumn(t, c, left = false)
                },
                case(
                    "Delete Column of a cols list",
                    "[cols=\"1,2,1\"]\n|===\n| a‸\n| b\n| c\n|===",
                    1,
                    2,
                    0,
                    ::deleteColumn,
                ),
                case("Delete Row", HEADER.replace("| a‸", "| a").replace("| c", "| ‸c"), 1, 2, 1, ::deleteRow),
                case("Sort", HEADER, 2, 2, 1) { t, c -> sortByColumn(t, c, descending = true) },
                case("Format Table of a row per line table", IMPLICIT, 2, 2, 1, ::formatTable),
                case("Enter", PLAIN, 3, 2, 0, ::addRowBelow),
                case(
                    "Delete Column down to one column",
                    "[cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|===",
                    2,
                    1,
                    0,
                    ::deleteColumn,
                ),
                case(
                    "Format Table of a one-column table",
                    "[%noheader,cols=\"1*\"]\n|===\n| a‸\n| b\n| c\n|===",
                    3,
                    1,
                    0,
                    ::formatTable,
                ),
                case(
                    "Insert Column in a table with a cols number",
                    "[cols=\"2\"]\n|===\n| a‸\n| b\n|===",
                    1,
                    3,
                    0,
                ) { t, c -> insertColumn(t, c, left = false) },
                case("Insert Table", "text\n\n‸", 4, 3, 1) { t, c -> newTable(t, c, 3, 3) },
                case(
                    "a cell with an escaped pipe and more lines",
                    "[cols=\"2*\"]\n|===\n| x \\| y‸\n| p\nq\n|===",
                    1,
                    2,
                    0,
                    ::formatTable,
                ),
            )
    }
}
