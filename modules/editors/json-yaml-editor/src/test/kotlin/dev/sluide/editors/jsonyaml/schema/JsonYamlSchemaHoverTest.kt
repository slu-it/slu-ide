package dev.sluide.editors.jsonyaml.schema

import dev.sluide.jsonschema.SchemaStore
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The hover of JSON and YAML editors: which schema, which document, and the guards. */
class JsonYamlSchemaHoverTest {
    @TempDir
    lateinit var cache: Path

    private val schemas by lazy { JsonSchemas(SchemaStore(cache), SchemaTestRefs.copies()) }
    private val hover by lazy { JsonYamlSchemaHover(schemas) { null } }

    @Test
    fun `a key of a package json shows the schema's documentation with the schema's name`() {
        val text = "{\"name\": \"a\"}"

        val markdown = hover.hover(Path.of("package.json"), text, 2) { false }

        assertNotNull(markdown)
        assertTrue("package.json" in markdown, markdown)
    }

    @Test
    fun `a key of a yaml workflow shows its documentation`() {
        val markdown = hover.hover(Path.of("/p/.github/workflows/ci.yml"), "name: x\n", 1) { false }

        assertNotNull(markdown)
        assertTrue("GitHub Workflow" in markdown, markdown)
    }

    @Test
    fun `the document at the offset decides the schema in a multi-document yaml file`() {
        cache.resolve("s.json").writeText("""{"properties": {"a": {"description": "the second one"}}}""")
        val file = cache.resolve("m.yaml")
        val text = "a: 1\n---\n# yaml-language-server: \$schema=./s.json\na: 2\n"

        assertNull(hover.hover(file, text, 0) { false })
        assertTrue("the second one" in hover.hover(file, text, text.lastIndexOf("a: 2")) { false }.orEmpty())
    }

    @Test
    fun `a file without a schema shows nothing`() {
        assertNull(hover.hover(Path.of("other.json"), "{\"name\": \"a\"}", 2) { false })
    }

    @Test
    fun `a text over the limit shows nothing`() {
        val text = "{\"name\": \"a\"}" + " ".repeat(SCHEMA_TEXT_LIMIT)

        assertNull(hover.hover(Path.of("package.json"), text, 2) { false })
    }

    @Test
    fun `a text with a syntax error shows nothing`() {
        assertEquals(null, hover.hover(Path.of("package.json"), "{\"name\": ", 2) { false })
    }

    private fun described(description: String) = """{"properties": {"a": {"description": "$description"}}}"""

    @Test
    fun `each document of a yaml file shows the documentation of its own schema`() {
        SchemaTestRefs.schemaFile(cache, "s1.json", described("first one"))
        SchemaTestRefs.schemaFile(cache, "s2.json", described("second one"))
        val text =
            "# yaml-language-server: \$schema=./s1.json\na: 1\n---\n# yaml-language-server: \$schema=./s2.json\na: 2\n"
        val file = cache.resolve("m.yaml")

        val first = hover.hover(file, text, text.indexOf("a: 1")) { false }.orEmpty()
        val second = hover.hover(file, text, text.indexOf("a: 2")) { false }.orEmpty()

        assertTrue("first one" in first && "second one" !in first, first)
        assertTrue("second one" in second && "first one" !in second, second)
    }

    @Test
    fun `a text of exactly the limit shows the documentation`() {
        val text = "{\"name\": \"a\"}"
        val file = Path.of("package.json")

        assertNotNull(hover.hover(file, text + " ".repeat(SCHEMA_TEXT_LIMIT - text.length), 2) { false })
        assertNull(hover.hover(file, text + " ".repeat(SCHEMA_TEXT_LIMIT - text.length + 1), 2) { false })
    }

    @Test
    fun `a cancelled question shows nothing`() {
        assertNull(hover.hover(Path.of("package.json"), "{\"name\": \"a\"}", 2) { true })
    }

    @Test
    fun `a local schema path outside the file's folder is read only inside the project folder`() {
        SchemaTestRefs.schemaFile(cache, "s.json", described("the a"))
        val file = cache.resolve("sub").also { it.toFile().mkdirs() }.resolve("d.json")
        val text = "{\"${'$'}schema\": \"../s.json\", \"a\": 1}"
        val offset = text.indexOf("\"a\"") + 1

        assertNull(hover.hover(file, text, offset) { false })
        assertTrue("the a" in JsonYamlSchemaHover(schemas) { cache }.hover(file, text, offset) { false }.orEmpty())
    }

    @Test
    fun `a json lines file shows nothing even when a schema is chosen, nor does a schema that is not here`() {
        val lines = cache.resolve("x.jsonl")
        SchemaTestRefs.choosePackageJson(schemas, lines)
        assertNull(hover.hover(lines, "{\"name\": \"a\"}\n", 2) { false })

        val remote = cache.resolve("x.json")
        SchemaTestRefs.chooseNotAvailable(schemas, remote)
        assertNull(hover.hover(remote, "{\"name\": \"a\"}", 2) { false })

        SchemaTestRefs.choosePackageJson(schemas, remote)
        assertNotNull(hover.hover(remote, "{\"name\": \"a\"}", 2) { false }, "the same file with a schema that is here")
    }
}
