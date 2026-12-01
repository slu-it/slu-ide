package dev.sluide.editors.jsonyaml.sources

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.SourceFix
import dev.sluide.editors.intelligence.SourceSeverity
import dev.sluide.editors.jsonyaml.schema.JsonSchemas
import dev.sluide.editors.jsonyaml.schema.MAX_DIAGNOSTICS
import dev.sluide.editors.jsonyaml.schema.SCHEMA_TEXT_LIMIT
import dev.sluide.editors.jsonyaml.schema.SchemaTestRefs
import dev.sluide.editors.jsonyaml.schema.schemaDiagnostics
import dev.sluide.editors.jsonyaml.schema.withSchemas
import dev.sluide.jsonschema.SchemaChoice
import dev.sluide.jsonschema.SchemaStore
import dev.sluide.jsonyaml.Finding
import dev.sluide.jsonyaml.FindingFix
import dev.sluide.jsonyaml.FindingSeverity
import dev.sluide.jsonyaml.TextEdit
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JsonYamlDiagnosticsTest {
    @TempDir
    lateinit var cache: Path

    private val schemas by lazy { JsonSchemas(SchemaStore(cache), SchemaTestRefs.copies()) }

    private fun withSchemas(base: DiagnosticsSource) = base.withSchemas(schemas) { null }

    @Test
    fun `a finding maps to a diagnostic with its range, severity, message, code and fix edits`() {
        val fix = FindingFix("Quote value", listOf(TextEdit(3, 5, "\"no\""), TextEdit(7, 7, "x")))
        val finding = Finding(3, 5, FindingSeverity.WARNING, "no is false", "yaml11-boolean", listOf(fix))

        val diagnostic = sourceDiagnostic(finding)

        assertEquals(3, diagnostic.start)
        assertEquals(5, diagnostic.end)
        assertEquals(SourceSeverity.WARNING, diagnostic.severity)
        assertEquals("no is false", diagnostic.message)
        assertEquals("yaml11-boolean", diagnostic.code)
        assertEquals(
            listOf(SourceFix("Quote value", listOf(OffsetEdit(3, 5, "\"no\""), OffsetEdit(7, 7, "x")))),
            diagnostic.fixes,
        )
    }

    @Test
    fun `an error finding maps to an error diagnostic without fixes`() {
        val diagnostic = sourceDiagnostic(Finding(0, 1, FindingSeverity.ERROR, "bad", "syntax"))

        assertEquals(SourceSeverity.ERROR, diagnostic.severity)
        assertEquals(emptyList(), diagnostic.fixes)
    }

    @Test
    fun `the JSON source takes the dialect from the path at each run`() {
        val text = "{\"a\": 1 /* c */}"

        assertEquals(
            listOf("comment"),
            jsonDiagnosticsSource.analyze(Path.of("a.json"), text) { false }.map { it.code },
        )
        assertEquals(emptyList(), jsonDiagnosticsSource.analyze(Path.of("a.jsonc"), text) { false })
    }

    @Test
    fun `the JSON source passes cancelled on`() {
        val text = "[" + "1,".repeat(5000) + "1]"
        var asked = 0

        jsonDiagnosticsSource.analyze(Path.of("a.json"), text) { asked++ >= 0 }

        assertTrue(asked > 0, "cancelled was never asked")
    }

    @Test
    fun `the YAML source reports the findings of the text`() {
        val diagnostics = yamlDiagnosticsSource.analyze(Path.of("a.yaml"), "country: no\n") { false }

        assertEquals(listOf("yaml11-boolean"), diagnostics.map { it.code })
        assertEquals(listOf("Quote value"), diagnostics.single().fixes.map { it.title })
    }

    @Test
    fun `the YAML source passes cancelled on`() {
        var asked = 0

        yamlDiagnosticsSource.analyze(Path.of("a.yaml"), "a: [" + "1, ".repeat(5000) + "1]\n") { asked++ >= 0 }

        assertTrue(asked > 0, "cancelled was never asked")
    }

    @Test
    fun `a wrong type in a package json is a schema warning named after the schema`() {
        val source = withSchemas(jsonDiagnosticsSource)

        val diagnostics = source.analyze(Path.of("package.json"), "{\"name\": 5}") { false }

        val warning = diagnostics.single()
        assertEquals(SourceSeverity.WARNING, warning.severity)
        assertEquals("schema: package.json", warning.code)
        assertEquals(9, warning.start)
        assertEquals(10, warning.end)
    }

    @Test
    fun `a file without a schema gets the checks of round 1 only`() {
        val source = withSchemas(jsonDiagnosticsSource)

        assertEquals(emptyList(), source.analyze(Path.of("other.json"), "{\"name\": 5}") { false })
    }

    @Test
    fun `the checks of round 1 stay first and unchanged before the schema warnings`() {
        val source = withSchemas(jsonDiagnosticsSource)
        val text = "{\"name\": 5, \"name\": 6}"

        val diagnostics = source.analyze(Path.of("package.json"), text) { false }

        val round1 = jsonDiagnosticsSource.analyze(Path.of("package.json"), text) { false }
        assertTrue(round1.isNotEmpty())
        assertEquals(round1, diagnostics.take(round1.size))
        assertTrue(diagnostics.size > round1.size, "schema warnings follow: $diagnostics")
        assertTrue(
            diagnostics
                .drop(round1.size)
                .all { it.code == "schema: package.json" && it.severity == SourceSeverity.WARNING },
        )
    }

    @Test
    fun `a syntax error ends the checks before the schema`() {
        val source = withSchemas(jsonDiagnosticsSource)

        val diagnostics = source.analyze(Path.of("package.json"), "{\"name\": 5,") { false }

        assertEquals(listOf("syntax"), diagnostics.map { it.code })
    }

    @Test
    fun `a text over the limit gets no schema warnings, one at the limit does`() {
        val file = Path.of("package.json")
        val text = "{\"name\": 5}"

        assertEquals(
            1,
            schemaDiagnostics(schemas, file, text + " ".repeat(SCHEMA_TEXT_LIMIT - text.length), null) { false }.size,
        )
        assertEquals(
            emptyList(),
            schemaDiagnostics(schemas, file, text + " ".repeat(SCHEMA_TEXT_LIMIT - text.length + 1), null) { false },
        )
    }

    @Test
    fun `a cancelled run gives no schema warnings`() {
        assertEquals(
            emptyList(),
            schemaDiagnostics(schemas, Path.of("package.json"), "{\"name\": 5}", null) { true },
        )
    }

    @Test
    fun `the choice of no schema turns the warnings off and removing it turns them on`() {
        val file = Path.of("package.json")
        val source = withSchemas(jsonDiagnosticsSource)
        schemas.choices.set(file, SchemaChoice(null))
        assertEquals(emptyList(), source.analyze(file, "{\"name\": 5}") { false })

        schemas.choices.set(file, null)
        assertEquals(1, source.analyze(file, "{\"name\": 5}") { false }.size)
    }

    @Test
    fun `a yaml file is checked against the schema of its path`() {
        val source = withSchemas(yamlDiagnosticsSource)
        val file = Path.of("/p/.github/workflows/ci.yml")

        val diagnostics = source.analyze(file, "on: push\njobs: 5\n") { false }

        assertEquals(listOf("schema: GitHub Workflow"), diagnostics.map { it.code }.distinct())
    }

    @Test
    fun `a missing required key brings the Add required keys fix`() {
        // a schema file next to the document: the workflow schema's jobs are oneOf and name no missing key
        cache.resolve("s.json").writeText("""{"type": "object", "required": ["a"]}""")
        val source = withSchemas(jsonDiagnosticsSource)
        val file = cache.resolve("d.json")

        val diagnostics = source.analyze(file, """{"${'$'}schema": "./s.json"}""") { false }

        assertEquals(listOf("schema: s.json"), diagnostics.map { it.code })
        val fix = diagnostics.single().fixes.single()
        assertEquals("Add required keys", fix.title)
        assertTrue(fix.edits.any { "\"a\"" in it.text }, fix.toString())
    }

    @Test
    fun `the fix keeps the edits' ranges and texts of the required keys`() {
        SchemaTestRefs.schemaFile(cache, "s.json", """{"type": "object", "required": ["a"]}""")
        val text = """{"${'$'}schema": "./s.json"}"""

        val diagnostic = withSchemas(jsonDiagnosticsSource).analyze(cache.resolve("d.json"), text) { false }.single()

        assertEquals(
            listOf(OffsetEdit(1, 1, "\n  "), OffsetEdit(22, 22, ",\n  \"a\": \"\"\n")),
            diagnostic.fixes.single().edits,
        )
    }

    @Test
    fun `a missing key in an implicit pair of a flow sequence has no edits, so no fix`() {
        SchemaTestRefs.schemaFile(
            cache,
            "s.json",
            """{"type": "array", "items": {"type": "object", "required": ["z"]}}""",
        )
        val text = "# yaml-language-server: \$schema=./s.json\n[a: 1]\n"

        val diagnostics = withSchemas(yamlDiagnosticsSource).analyze(cache.resolve("d.yaml"), text) { false }

        assertEquals(listOf("schema: s.json"), diagnostics.map { it.code })
        assertEquals(emptyList(), diagnostics.single().fixes)
    }

    @Test
    fun `a jsonc file is read as json, comments included`() {
        val file = cache.resolve("x.jsonc")
        SchemaTestRefs.choosePackageJson(schemas, file)

        val diagnostics = withSchemas(jsonDiagnosticsSource).analyze(file, "{/* c */ \"name\": 5}") { false }

        assertEquals(listOf("schema: package.json"), diagnostics.map { it.code })
    }

    @Test
    fun `a json lines file has no schema warnings even when a schema is chosen`() {
        val file = cache.resolve("x.jsonl")
        SchemaTestRefs.choosePackageJson(schemas, file)

        assertEquals(emptyList(), withSchemas(jsonDiagnosticsSource).analyze(file, "{\"name\": 5}\n") { false })
    }

    @Test
    fun `a file that is neither json nor yaml has no schema warnings even when a schema is chosen`() {
        val file = cache.resolve("x.txt")
        SchemaTestRefs.choosePackageJson(schemas, file)

        assertEquals(emptyList(), schemaDiagnostics(schemas, file, "{\"name\": 5}", null) { false })
    }

    @Test
    fun `a schema that is not downloaded gives no warnings`() {
        val file = cache.resolve("x.json")
        SchemaTestRefs.chooseNotAvailable(schemas, file)

        assertEquals(emptyList(), withSchemas(jsonDiagnosticsSource).analyze(file, "{\"name\": 5}") { false })
    }

    @Test
    fun `a local schema path outside the file's folder is read only inside the project folder`() {
        SchemaTestRefs.schemaFile(cache, "s.json", """{"type": "object", "required": ["a"]}""")
        val file = cache.resolve("sub").also { it.toFile().mkdirs() }.resolve("d.json")
        val text = """{"${'$'}schema": "../s.json"}"""

        assertEquals(emptyList(), withSchemas(jsonDiagnosticsSource).analyze(file, text) { false })
        val inProject = jsonDiagnosticsSource.withSchemas(schemas) { cache }.analyze(file, text) { false }
        assertEquals(listOf("schema: s.json"), inProject.map { it.code })
    }

    @Test
    fun `a file outside the project folder reads the schema next to it`() {
        val other = cache.resolve("other").also { it.toFile().mkdirs() }
        SchemaTestRefs.schemaFile(other, "s.json", """{"type": "object", "required": ["a"]}""")
        val project = cache.resolve("project").also { it.toFile().mkdirs() }
        val text = """{"${'$'}schema": "./s.json"}"""

        val diagnostics =
            jsonDiagnosticsSource
                .withSchemas(schemas) {
                    project
                }.analyze(other.resolve("d.json"), text) { false }

        assertEquals(listOf("schema: s.json"), diagnostics.map { it.code })
    }

    @Test
    fun `only a document with a schema is checked, the others of the file are not`() {
        SchemaTestRefs.schemaFile(cache, "s.json", """{"type": "object", "required": ["z"]}""")
        val text = "a: 1\n---\n# yaml-language-server: \$schema=./s.json\nb: 2\n"

        val diagnostics = withSchemas(yamlDiagnosticsSource).analyze(cache.resolve("m.yaml"), text) { false }

        assertEquals(listOf("schema: s.json"), diagnostics.map { it.code })
        assertTrue(diagnostics.single().start >= text.indexOf("b: 2"), "in the second document: $diagnostics")
    }

    @Test
    fun `a yaml object with a merge key is not asked for the keys the merge may bring`() {
        SchemaTestRefs.schemaFile(cache, "s.json", """{"type": "object", "required": ["a"]}""")
        val text = "# yaml-language-server: \$schema=./s.json\nbase: &b\n  a: 1\n<<: *b\n"

        assertEquals(emptyList(), withSchemas(yamlDiagnosticsSource).analyze(cache.resolve("d.yaml"), text) { false })
    }

    @Test
    fun `the schema warnings together with the checks stay under the cap`() {
        SchemaTestRefs.schemaFile(cache, "s.json", """{"type": "object", "additionalProperties": {"type": "string"}}""")
        // 450 keys twice with strings: only round 1 warns; 600 keys once with numbers: only the schema warns
        val repeated = (1..450).joinToString(",") { "\"d$it\": \"x\", \"d$it\": \"y\"" }
        val numbers = (1..600).joinToString(",") { "\"e$it\": 1" }
        val text = """{"${'$'}schema": "./s.json", $repeated, $numbers}"""
        val file = cache.resolve("d.json")

        val checks = jsonDiagnosticsSource.analyze(file, text) { false }.size
        val schema = schemaDiagnostics(schemas, file, text, null) { false }.size
        val diagnostics = withSchemas(jsonDiagnosticsSource).analyze(file, text) { false }

        assertTrue(checks < MAX_DIAGNOSTICS && schema < MAX_DIAGNOSTICS, "each part alone: $checks and $schema")
        assertTrue(checks + schema > MAX_DIAGNOSTICS, "together over the cap: $checks and $schema")
        assertEquals(MAX_DIAGNOSTICS, diagnostics.size)
    }

    @Test
    fun `a cancel while the tree is built ends the schema check, though later questions say go on`() {
        SchemaTestRefs.schemaFile(cache, "s.json", """{"type": "object", "additionalProperties": {"type": "string"}}""")
        // more than 1024 tokens: the tree builder asks, and only its first question says stop
        val members = (1..2000).joinToString(",") { "\"e$it\": 1" }
        val text = """{"${'$'}schema": "./s.json", $members}"""
        var asked = 0

        val found = schemaDiagnostics(schemas, cache.resolve("d.json"), text, null) { asked++ == 0 }

        assertEquals(emptyList(), found)
        assertTrue(asked > 0, "the tree builder asked")
    }
}
