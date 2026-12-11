package dev.sluide.editors.core

import dev.sluide.projectdata.ProjectDataStore
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The hidden status line metrics in `shared.json` ([SharedStatusLineChoices]); a plain observable set, no display. */
class SharedStatusLineChoicesTest {
    @TempDir
    lateinit var dir: Path

    private lateinit var store: ProjectDataStore
    private val mapper = JsonMapper()

    @BeforeEach
    fun setUp() {
        store = ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList())
    }

    private fun seed(json: String) {
        val node = mapper.readTree(json)
        store.updateShared { root -> node.properties().forEach { (name, value) -> root.set(name, value) } }
    }

    private fun stored() = store.readShared()?.get("statusLine")

    @Test
    fun `nothing is hidden without a saved choice`() {
        assertTrue(SharedStatusLineChoices(store).hidden.isEmpty())
    }

    @Test
    fun `reads the hidden metrics once, ignoring names that are no metric`() {
        seed("""{"statusLine":{"hidden":["LINE_ENDINGS","Words","NOPE",3,null,"SIZE"]}}""")

        val choices = SharedStatusLineChoices(store)
        assertEquals(setOf(StatusMetric.LINE_ENDINGS, StatusMetric.SIZE), choices.hidden.toSet())
        seed("""{"statusLine":{"hidden":["CARET"]}}""")

        assertEquals(setOf(StatusMetric.LINE_ENDINGS, StatusMetric.SIZE), choices.hidden.toSet())
    }

    @Test
    fun `reads the file on the first access, not when made`() {
        val choices = SharedStatusLineChoices(store)
        seed("""{"statusLine":{"hidden":["CARET"]}}""")

        assertEquals(setOf(StatusMetric.CARET), choices.hidden.toSet())
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            """{"statusLine":"LINES"}""",
            """{"statusLine":["LINES"]}""",
            """{"statusLine":{"hidden":"LINES"}}""",
            """{"statusLine":{"hidden":{"LINES":true}}}""",
        ],
    )
    fun `a field of another shape reads as nothing hidden`(json: String) {
        seed(json)

        assertTrue(SharedStatusLineChoices(store).hidden.isEmpty())
    }

    @Test
    fun `every change writes the hidden metrics in their order, keeping the other fields, and is read back`() {
        seed("""{"colors":{"saved":["#ff0000"]}}""")
        val choices = SharedStatusLineChoices(store)

        choices.hidden += StatusMetric.LINE_ENDINGS
        assertEquals("""{"hidden":["LINE_ENDINGS"]}""", stored().toString())
        choices.hidden += StatusMetric.CARET

        assertEquals("""{"hidden":["CARET","LINE_ENDINGS"]}""", stored().toString())
        assertEquals("""{"saved":["#ff0000"]}""", store.readShared()?.get("colors").toString())
        assertEquals(setOf(StatusMetric.CARET, StatusMetric.LINE_ENDINGS), SharedStatusLineChoices(store).hidden)
    }

    @Test
    fun `showing every metric again removes the field`() {
        seed("""{"colors":{"saved":["#ff0000"]},"statusLine":{"hidden":["WORDS","LINES"]}}""")
        val choices = SharedStatusLineChoices(store)

        choices.hidden -= StatusMetric.WORDS
        assertEquals("""{"hidden":["LINES"]}""", stored().toString())
        choices.hidden -= StatusMetric.LINES

        assertNull(stored())
        assertEquals("""{"saved":["#ff0000"]}""", store.readShared()?.get("colors").toString())
    }
}
