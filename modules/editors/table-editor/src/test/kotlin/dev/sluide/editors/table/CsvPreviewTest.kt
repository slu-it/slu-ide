package dev.sluide.editors.table

import dev.sluide.editors.preview.LiveUpdate
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CsvPreviewTest {
    private val people = "name,age\nBob,7\nAda,36\n"

    private fun build(
        name: String,
        text: String,
        state: Any? = null,
    ) = CsvPreview.build(text, Path.of(name), false, Path.of("."), state)

    @Test
    fun `a live build on another thread gives the page load would show`() {
        val pool = Executors.newSingleThreadExecutor()
        try {
            val built = pool.submit(Callable { build("a.csv", people) }).get()

            assertEquals(CsvRenderer.render(people, ',', false), built.html)
            assertEquals(LiveUpdate.RELOAD, CsvPreview.liveUpdate)
            assertNull(built.problem)
            assertTrue(built.body.contains("csv-table"))
            assertEquals(build("b.csv", "").frame, built.frame)
        } finally {
            pool.shutdown()
        }
    }

    @Test
    fun `the delimiter comes from the extension and the text`() {
        assertEquals(
            CsvRenderer.render("a;b\n1;2\n", ';', false),
            build("a.csv", "a;b\n1;2\n").html,
        )
        assertEquals(
            CsvRenderer.render("a,b\t1,2\n", '\t', false),
            build("a.tsv", "a,b\t1,2\n").html,
        )
    }

    @Test
    fun `a live build uses the table state it is given`() {
        val state = TableState(header = false, sortColumn = 1, descending = true, filters = listOf("x", ""))

        assertEquals(CsvRenderer.render(people, ',', false, state = state), build("a.csv", people, state).html)
    }
}
