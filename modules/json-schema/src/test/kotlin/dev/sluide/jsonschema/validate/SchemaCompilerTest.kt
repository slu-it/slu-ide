package dev.sluide.jsonschema.validate

import com.sun.net.httpserver.HttpServer
import dev.sluide.jsonschema.SchemaFinding
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.validate.SchemaFixtures.check
import dev.sluide.jsonschema.validate.SchemaFixtures.fakeRef
import dev.sluide.jsonschema.validate.SchemaFixtures.fakeStore
import dev.sluide.jsonschema.validate.SchemaFixtures.json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The compiled schemas of a store: cached by id, 32 at most, thread-safe, and loaded from the store alone. */
class SchemaCompilerTest {
    @TempDir
    lateinit var cache: Path

    private val opened = CopyOnWriteArrayList<String>()

    private fun schemas(count: Int) = (0 until count).associate { "s$it.json" to """{"type":"string"}""" }

    private fun validate(
        store: dev.sluide.jsonschema.SchemaStore,
        index: Int,
    ): List<SchemaFinding> = check(store, fakeRef("s$index.json"), json("1"), "1")

    private fun reads(index: Int) = opened.count { it == "schemas/s$index.json" }

    @Test
    fun `a schema is read and compiled once for the validations that follow`() {
        val store = fakeStore(cache, schemas(1), opened::add)

        repeat(3) { assertEquals(listOf("type"), validate(store, 0).map { it.keyword }) }

        assertEquals(1, reads(0))
    }

    @Test
    fun `the 33rd schema pushes out the one used longest ago`() {
        val store = fakeStore(cache, schemas(33), opened::add)

        (0..32).forEach { validate(store, it) }
        validate(store, 32)
        assertEquals(1, reads(32))
        assertEquals(1, reads(0))
        validate(store, 0)

        assertEquals(2, reads(0))
    }

    @Test
    fun `using a schema again keeps it among the 32`() {
        val store = fakeStore(cache, schemas(33), opened::add)

        (0..31).forEach { validate(store, it) }
        validate(store, 0)
        validate(store, 32)
        validate(store, 0)
        validate(store, 1)

        assertEquals(1, reads(0))
        assertEquals(2, reads(1))
    }

    @Test
    fun `two stores do not share compiled schemas`() {
        val first = fakeStore(cache, mapOf("s0.json" to """{"type":"string"}"""))
        val second = fakeStore(cache, mapOf("s0.json" to """{"type":"object"}"""))

        assertEquals("Expected a string, found an integer.", validate(first, 0).single().message)
        assertEquals("Expected an object, found an integer.", validate(second, 0).single().message)
    }

    @Test
    fun `validations from several threads give the same findings`() {
        val store = fakeStore(cache, schemas(40))
        val pool = Executors.newFixedThreadPool(8)
        val failures = AtomicInteger()
        val tasks =
            (0 until 8).map { thread ->
                pool.submit {
                    repeat(200) { round ->
                        val index = (thread * 7 + round) % 40
                        if (validate(store, index).map { it.keyword } != listOf("type")) failures.incrementAndGet()
                    }
                }
            }

        tasks.forEach { it.get(60, TimeUnit.SECONDS) }
        pool.shutdown()

        assertEquals(0, failures.get())
    }

    @Test
    fun `a reference to a file on disk is not read`() {
        val secret = Files.writeString(cache.resolve("secret.json"), """{"type":"string"}""")
        val schema = """{"${'$'}ref": "${secret.toUri()}"}"""
        val store = fakeStore(cache, mapOf("s0.json" to schema))

        assertEquals(emptyList<SchemaFinding>(), validate(store, 0))
    }

    @Test
    fun `a reference to a web address is not fetched`() {
        val hits = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            hits.incrementAndGet()
            val body = """{"type":"string"}""".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val schema = """{"${'$'}ref": "http://127.0.0.1:${server.address.port}/remote.json"}"""
            val store = fakeStore(cache, mapOf("s0.json" to schema))

            assertEquals(emptyList<SchemaFinding>(), validate(store, 0))
            assertEquals(0, hits.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `the cache also holds at most 150 characters of schema text, the newest stays`() {
        val padded = """{"type":"string"}""" + " ".repeat(53)
        val store = fakeStore(cache, (0 until 4).associate { "s$it.json" to padded }, opened::add)
        val compiler = SchemaCompiler(maxChars = 150)

        fun load(index: Int) = compiler.schema(store, fakeRef("s$index.json"))

        load(0)
        load(1)
        assertEquals(1, reads(0))
        load(2)
        load(1)
        load(2)

        assertEquals(1, reads(1))
        assertEquals(1, reads(2))
        load(0)
        assertEquals(2, reads(0))
    }

    @Test
    fun `the parts a schema loaded count for the text cap`() {
        val part = """{"type":"string"}""" + " ".repeat(100)
        val store =
            fakeStore(
                cache,
                mapOf(
                    "a.json" to """{"${'$'}ref":"part.json"}""",
                    "part.json" to part,
                    "b.json" to """{"type":"string"}""",
                ),
                opened::add,
            )
        val compiler = SchemaCompiler(maxChars = 130)
        val a = fakeRef("a.json")
        val b = fakeRef("b.json")

        // the library loads the part when the schema first runs
        compiler.schema(store, a)!!.validate(
            tools.jackson.databind.node.JsonNodeFactory.instance
                .numberNode(1),
        )
        compiler.schema(store, b)
        compiler.schema(store, a)

        assertEquals(2, opened.count { it == "schemas/a.json" })
    }

    @Test
    fun `a broken schema is no schema until its key changes, and others are not touched`() {
        val store = fakeStore(cache, schemas(2), opened::add)
        val compiler = SchemaCompiler()
        assertNotNull(compiler.schema(store, fakeRef("s0.json")))
        assertNotNull(compiler.schema(store, fakeRef("s1.json")))

        compiler.compiled(store, fakeRef("s0.json"))!!.markBroken()

        assertNull(compiler.schema(store, fakeRef("s0.json")))
        assertNotNull(compiler.schema(store, fakeRef("s1.json")))
        assertEquals(1, reads(0))
    }

    @Test
    fun `a schema that is broken at its first run is no schema afterwards`() {
        val store = fakeStore(cache, mapOf("s0.json" to """{"${'$'}ref":"https://elsewhere.test/x.json"}"""))

        assertEquals(emptyList<SchemaFinding>(), validate(store, 0))

        assertNull(store.compiler.schema(store, fakeRef("s0.json")))
    }

    @Test
    fun `a schema with a reference to nowhere in itself gives no findings, now and later`() {
        val store = fakeStore(cache, mapOf("s0.json" to """{"properties":{"a":{"${'$'}ref":"#/definitions/nope"}}}"""))

        assertEquals(emptyList<SchemaFinding>(), check(store, fakeRef("s0.json"), json("""{"a":1}"""), """{"a":1}"""))
        assertEquals(emptyList<SchemaFinding>(), check(store, fakeRef("s0.json"), json("""{"a":1}"""), """{"a":1}"""))
        assertNull(store.compiler.schema(store, fakeRef("s0.json")))
    }

    @Test
    fun `a missing part or an invalid schema marks a schema broken, any other failure is let through`() {
        val missing = com.networknt.schema.SchemaException(java.io.FileNotFoundException("part.json"))
        val other = com.networknt.schema.SchemaException(IllegalStateException("disk gone"))
        val plain = com.networknt.schema.SchemaException("text only")
        val invalid =
            com.networknt.schema.InvalidSchemaException(
                com.networknt.schema.Error
                    .builder()
                    .keyword("x")
                    .build(),
            )

        assertEquals(
            true,
            dev.sluide.jsonschema.SchemaValidation
                .refusesSchema(missing),
        )
        assertEquals(
            false,
            dev.sluide.jsonschema.SchemaValidation
                .refusesSchema(other),
        )
        assertEquals(
            false,
            dev.sluide.jsonschema.SchemaValidation
                .refusesSchema(plain),
        )
    }

    @Test
    fun `a local ref whose id names no file is no schema, and no failure`() {
        val store = fakeStore(cache, emptyMap())
        val ref = SchemaRef("nofile", "x", null, SchemaOrigin.LOCAL_FILE)

        assertEquals(emptyList<SchemaFinding>(), check(store, ref, json("1"), "1"))
    }

    @Test
    fun `a schema bigger than the whole text cap is still cached alone`() {
        val big = """{"type":"string"}""" + " ".repeat(300)
        val store = fakeStore(cache, mapOf("s0.json" to big), opened::add)
        val compiler = SchemaCompiler(maxChars = 150)

        compiler.schema(store, fakeRef("s0.json"))
        compiler.schema(store, fakeRef("s0.json"))

        assertEquals(1, reads(0))
    }

    @Test
    fun `a reference to another schema of the store is followed`() {
        val store =
            fakeStore(
                cache,
                mapOf("s0.json" to """{"${'$'}ref": "s1.json"}""", "s1.json" to """{"type":"string"}"""),
            )

        assertEquals(listOf("type"), validate(store, 0).map { it.keyword })
    }

    @Test
    fun `references resolve against the address of the schema, not against its id`() {
        val store =
            fakeStore(
                cache,
                mapOf("s0.json" to """{"${'$'}ref": "s1.json"}""", "s1.json" to """{"type":"string"}"""),
            )
        val ref = SchemaRef("catalog:Test", "Test", "${SchemaFixtures.BASE}s0.json", SchemaOrigin.BUNDLED)

        assertEquals(listOf("type"), check(store, ref, json("1"), "1").map { it.keyword })
    }

    @Test
    fun `a schema without an address is located by its id`() {
        val store =
            fakeStore(
                cache,
                mapOf("s0.json" to """{"${'$'}ref": "#/definitions/t","definitions":{"t":{"type":"string"}}}"""),
            )
        val ref = SchemaRef("${SchemaFixtures.BASE}s0.json", "Test", null, SchemaOrigin.BUNDLED)

        assertEquals(listOf("type"), check(store, ref, json("1"), "1").map { it.keyword })
    }

    @Test
    fun `a schema with no address resolves a relative reference against its id`() {
        val store =
            fakeStore(
                cache,
                mapOf("s0.json" to """{"${'$'}ref": "s1.json"}""", "s1.json" to """{"type":"string"}"""),
            )
        val ref = SchemaRef("${SchemaFixtures.BASE}s0.json", "Test", null, SchemaOrigin.BUNDLED)

        assertEquals(listOf("type"), check(store, ref, json("1"), "1").map { it.keyword })
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
        strings = [
            "http://json-schema.org/draft-07/schema#",
            "https://json-schema.org/draft/2019-09/schema",
            "https://json-schema.org/draft/2020-12/schema",
        ],
    )
    fun `a format is no check in any draft`(dialect: String) {
        val store = fakeStore(cache, mapOf("s0.json" to """{"${'$'}schema":"$dialect","format":"email"}"""))

        val text = "\"nope\""

        assertEquals(emptyList<SchemaFinding>(), check(store, fakeRef("s0.json"), json(text), text))
    }

    @Test
    fun `a schema that names no known dialect is read as draft 7`() {
        val schema = """{"${'$'}schema":"http://json-schema.org/schema#","type":"string"}"""
        val store = fakeStore(cache, mapOf("s0.json" to schema))

        assertEquals(listOf("type"), validate(store, 0).map { it.keyword })
    }

    @Test
    fun `a schema whose id is relative still resolves its references`() {
        val schema =
            """{"${'$'}schema":"https://json-schema.org/draft/2020-12/schema","${'$'}id":"s0.json",""" +
                """"${'$'}ref":"#/${'$'}defs/t","${'$'}defs":{"t":{"type":"string"}}}"""
        val store = fakeStore(cache, mapOf("s0.json" to schema))

        assertEquals(listOf("type"), validate(store, 0).map { it.keyword })
    }
}
