package dev.sluide.jsonschema.walk

import dev.sluide.jsonschema.SchemaCompletion
import dev.sluide.jsonyaml.PathSegment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.system.measureTimeMillis

/** Schemas that try to loop or to be slow. The time limits are about ten times what a quiet run takes. */
class SchemaWalkHostileTest {
    private fun complete(
        schema: String,
        marked: String,
    ): List<String> {
        val (store, ref) = FakeSchemas.single(schema)
        val spot = FakeSchemas.spot(marked, false)
        return SchemaCompletion.items(store, ref, spot.doc, spot.place, false).map { it.label }
    }

    @Test
    fun `a schema that contains itself in every combinator still completes`() {
        val schema =
            j(
                """{'properties':{'a':{'§ref':'#'},'b':{'allOf':[{'§ref':'#'}],'anyOf':[{'§ref':'#'}],
                'oneOf':[{'§ref':'#'}],'if':{'§ref':'#'},'then':{'§ref':'#'},'items':{'§ref':'#'}}},
                'allOf':[{'§ref':'#'}],'dependencies':{'x':{'§ref':'#'}}}""",
            )
        assertEquals(listOf("a", "b"), complete(schema, j("""{'a':{'a':{'b':{'‸'}}}}""")))
        assertEquals(listOf("a", "b"), complete(schema, j("""{'b':[{'‸'}]}""")))
    }

    @Test
    fun `references that point at each other without end give nothing and do not hang`() {
        val schema =
            j(
                """{'properties':{'x':{'§ref':'#/definitions/a'}},'definitions':{'a':{'§ref':'#/definitions/b'},'b':{'§ref':'#/definitions/a'}}}""",
            )
        assertEquals(emptyList<String>(), complete(schema, j("""{'x':{'‸'}}""")))
    }

    @Test
    fun `a chain of 200 references stops at the depth cap`() {
        val chain = (0 until 200).joinToString(",") { """'d$it':{'§ref':'#/definitions/d${it + 1}'}""" }
        val schema =
            j(
                """{'properties':{'x':{'§ref':'#/definitions/d0'}},'definitions':{$chain,'d200':{'properties':{'deep':{}}}}}""",
            )
        assertEquals(emptyList<String>(), complete(schema, j("""{'x':{'‸'}}""")))
        val short =
            j(
                """{'properties':{'x':{'§ref':'#/definitions/d0'}},'definitions':{'d0':{'§ref':'#/definitions/d1'},'d1':{'properties':{'deep':{}}}}}""",
            )
        assertEquals(listOf("deep"), complete(short, j("""{'x':{'‸'}}""")))
    }

    @Test
    fun `a schema with 10000 properties completes quickly`() {
        val props =
            (0 until 10_000).joinToString(
                ",",
            ) { """'p$it':{'type':'string','description':'d$it','default':'v'}""" }
        val schema = j("""{'properties':{$props}}""")
        var labels = emptyList<String>()
        val millis = measureTimeMillis { labels = complete(schema, "{‸}") }
        assertEquals(10_000, labels.size)
        assertTrue(millis < LIMIT_MS, "took $millis ms")
    }

    @Test
    fun `a path 5000 steps deep into a recursive schema is walked quickly`() {
        val schema = j("""{'properties':{'n':{'§ref':'#'},'leaf':{}}}""")
        val (store, ref) = FakeSchemas.single(schema)
        val walker = SchemaWalker(checkNotNull(SchemaIndexes.of(store, ref)))
        val path = List(5000) { PathSegment.Key("n") }
        var found = 0
        val millis = measureTimeMillis { found = walker.schemasAt(path).count { !it.annotationOnly } }
        assertEquals(1, found)
        assertTrue(millis < LIMIT_MS, "took $millis ms")
    }

    @Test
    fun `thousands of branches and patterns stay bounded`() {
        val branches = (0 until 3000).joinToString(",") { """{'properties':{'k$it':{}}}""" }
        val patterns = (0 until 3000).joinToString(",") { """'^p$it$':{'description':'x'}""" }
        val schema = j("""{'oneOf':[$branches],'patternProperties':{$patterns}}""")
        var labels = emptyList<String>()
        val millis = measureTimeMillis { labels = complete(schema, "{‸}") }
        assertTrue(labels.size in 1..3000)
        assertTrue(millis < LIMIT_MS, "took $millis ms")
    }

    @Test
    fun `a catastrophic patternProperties regex costs one time budget and then nothing`() {
        val schema =
            j("""{'patternProperties':{'^(.*a){25}$':{'title':'Hostile'},'^k$':{'title':'K'}},'properties':{'p':{}}}""")
        val (store, ref) = FakeSchemas.single(schema)
        val index = checkNotNull(SchemaIndexes.of(store, ref))
        val hostile = listOf(PathSegment.Key("a".repeat(29) + "b"))
        var found = 0
        // the budget is 30 ms: ten times that
        val first = measureTimeMillis { found = SchemaWalker(index).schemasAt(hostile).size }
        assertEquals(0, found)
        assertTrue(first < 300, "the first lookup took $first ms")
        // the pattern is gone for this index, for new walkers too: twenty more would cost 600 ms at 30 ms each
        val rest = measureTimeMillis { repeat(20) { SchemaWalker(index).schemasAt(hostile) } }
        assertTrue(rest < 100, "twenty more lookups took $rest ms")
        // the other patterns still work
        assertEquals(1, SchemaWalker(index).schemasAt(listOf(PathSegment.Key("k"))).size)
    }

    private companion object {
        const val LIMIT_MS = 2000L
    }
}
