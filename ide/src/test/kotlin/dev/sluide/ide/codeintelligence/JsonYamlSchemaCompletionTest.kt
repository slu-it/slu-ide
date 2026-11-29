package dev.sluide.ide.codeintelligence

import dev.sluide.fileviewers.EditorMenuTarget
import dev.sluide.fileviewers.ExtensibleCodeEditor
import dev.sluide.jsonschema.DownloadResult
import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaChoice
import dev.sluide.jsonschema.SchemaStore
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.Node
import javafx.scene.control.MenuItem
import javafx.util.Subscription
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** The completion of JSON and YAML editors from the schema of the document at the caret: mapping and guards. */
class JsonYamlSchemaCompletionTest {
    @TempDir
    lateinit var cache: Path

    private val schemas by lazy { JsonSchemas(SchemaStore(cache), SchemaTestRefs.copies()) }

    private class Editor(
        file: Path,
        override val text: String,
    ) : ExtensibleCodeEditor {
        override val file = SimpleObjectProperty(file)
        override val lineCount: Int get() = 1

        override fun lineText(line: Int) = text

        override val shownLines: IntRange get() = IntRange.EMPTY

        override fun onShownLinesChanged(action: () -> Unit) = Subscription.EMPTY

        override fun addContextMenuItems(items: (EditorMenuTarget) -> List<MenuItem>) {}

        override fun addGutterColumn(
            width: Double,
            column: (paragraph: Int) -> Node?,
        ) {}

        override fun refreshGutter() {}
    }

    @Test
    fun `a started key of a package json completes to the schema's key with its detail, documentation and range`() {
        val text = "{\"na\"}"

        val answer = schemaCompletions(schemas, Path.of("package.json"), text, 3, null)

        // the token `"na"` including its quotes is replaced
        assertEquals(1, answer.anchor)
        val name = answer.items.single { it.label == "name" }
        assertTrue(name.insertText.startsWith("\"name\""), name.insertText)
        assertNotNull(name.detail)
        assertNotNull(name.documentation)
        assertEquals(5, name.replaceEnd)
    }

    @Test
    fun `a started key in a workflow completes in yaml`() {
        val answer = schemaCompletions(schemas, Path.of("/p/.github/workflows/ci.yml"), "na", 2, null)

        assertEquals(0, answer.anchor)
        assertEquals("name: ", answer.items.single { it.label == "name" }.insertText)
    }

    @Test
    fun `a file without a schema has no items`() {
        assertEquals(emptyList(), schemaCompletions(schemas, Path.of("other.json"), "{\"na\"}", 3, null).items)
    }

    @Test
    fun `a text over the limit has no items`() {
        val text = "{\"na\"}" + " ".repeat(SCHEMA_TEXT_LIMIT)

        assertEquals(emptyList(), schemaCompletions(schemas, Path.of("package.json"), text, 3, null).items)
    }

    @Test
    fun `a caret outside the text has no items instead of failing`() {
        assertEquals(emptyList(), schemaCompletions(schemas, Path.of("package.json"), "{}", 99, null).items)
    }

    @Test
    fun `the triggers are the quote for JSON and the default for YAML`() {
        assertEquals(listOf("\""), JsonYamlSchemaCompletionSource(schemas, { null }, false).triggerCharacters)
        assertEquals(listOf("."), JsonYamlSchemaCompletionSource(schemas, { null }, true).triggerCharacters)
    }

    @Test
    fun `the future completes with no items even when the work throws an Error`() {
        val throwing =
            object : SchemaChoices by InMemorySchemaChoices() {
                override fun get(file: Path): SchemaChoice? = throw StackOverflowError("simulated")
            }
        val broken =
            JsonSchemas(
                SchemaStore(cache),
                SchemaCatalog(),
                throwing,
                SchemaTestRefs.copies(),
            ) { _, _ -> DownloadResult(true, "") }
        val editor = Editor(Path.of("package.json"), "{\"na\"}")

        val future = JsonYamlSchemaCompletionSource(broken, { null }, false).complete(editor, 3)

        val answer =
            try {
                future.get(5, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                fail("the future stayed pending")
            }
        assertEquals(emptyList(), answer.items)
    }

    @Test
    fun `the editor's text and caret are completed on a virtual thread`() {
        val editor = Editor(Path.of("package.json"), "{\"na\"}")

        val answer =
            JsonYamlSchemaCompletionSource(
                schemas,
                { null },
                false,
            ).complete(editor, 3).get(10, TimeUnit.SECONDS)

        assertTrue(answer.items.any { it.label == "name" })
    }

    private val nameSchema = """{"properties": {"name": {"type": "string", "description": "the name"}}}"""

    private fun labels(
        file: Path,
        text: String,
        caret: Int,
        root: Path? = null,
    ) = schemaCompletions(schemas, file, text, caret, root).items.map { it.label }

    @Test
    fun `a text of exactly the limit completes`() {
        val text = "{\"na\"}"

        val padded = text + " ".repeat(SCHEMA_TEXT_LIMIT - text.length)

        assertTrue("name" in labels(Path.of("package.json"), padded, 3))
        assertEquals(emptyList(), labels(Path.of("package.json"), padded + " ", 3))
    }

    @Test
    fun `the schema of the document's own key is used when the text has a tree`() {
        SchemaTestRefs.schemaFile(cache, "s.json", nameSchema)
        val text = "{\"${'$'}schema\": \"./s.json\", \"na\": 1}"

        assertEquals(listOf("name"), labels(cache.resolve("d.json"), text, text.indexOf("na") + 2))
    }

    @Test
    fun `a local schema path outside the file's folder completes only with the project folder`() {
        SchemaTestRefs.schemaFile(cache, "s.json", nameSchema)
        val file = cache.resolve("sub").also { it.toFile().mkdirs() }.resolve("d.json")
        val text = "{\"${'$'}schema\": \"../s.json\", \"na\": 1}"
        val caret = text.indexOf("na") + 2

        assertEquals(emptyList(), labels(file, text, caret))
        assertEquals(listOf("name"), labels(file, text, caret, root = cache))
    }

    @Test
    fun `the second document of a yaml file completes from its own modeline`() {
        SchemaTestRefs.schemaFile(cache, "s.json", nameSchema)
        val text = "na: 1\n---\n# yaml-language-server: \$schema=./s.json\nna: 1\n"

        assertEquals(emptyList(), labels(cache.resolve("m.yaml"), text, 2))
        assertEquals(listOf("name"), labels(cache.resolve("m.yaml"), text, text.lastIndexOf("na") + 2))
    }

    @Test
    fun `a text without a tree while typing completes from the modeline of the document at the caret`() {
        SchemaTestRefs.schemaFile(cache, "s.json", nameSchema)
        val text = "a: 1\n---\n# yaml-language-server: \$schema=./s.json\nna: 1\nb: [\n"

        assertEquals(listOf("name"), labels(cache.resolve("m.yaml"), text, text.indexOf("na: 1") + 2))
    }

    @Test
    fun `a json lines file has no items even when a schema is chosen, nor does a schema that is not here`() {
        val lines = cache.resolve("x.jsonl")
        SchemaTestRefs.choosePackageJson(schemas, lines)
        assertEquals(emptyList(), labels(lines, "{\"na\"}", 3))

        val remote = cache.resolve("x.json")
        SchemaTestRefs.chooseNotAvailable(schemas, remote)
        assertEquals(emptyList(), labels(remote, "{\"na\"}", 3))

        SchemaTestRefs.choosePackageJson(schemas, remote)
        assertTrue("name" in labels(remote, "{\"na\"}", 3), "the same file with a schema that is here")
    }

    @Test
    fun `the source passes the project folder of its window on`() {
        SchemaTestRefs.schemaFile(cache, "s.json", nameSchema)
        val file = cache.resolve("sub").also { it.toFile().mkdirs() }.resolve("d.json")
        val text = "{\"${'$'}schema\": \"../s.json\", \"na\": 1}"

        val answer =
            JsonYamlSchemaCompletionSource(schemas, { cache }, false)
                .complete(Editor(file, text), text.indexOf("na") + 2)
                .get(10, TimeUnit.SECONDS)

        assertEquals(listOf("name"), answer.items.map { it.label })
    }

    @Test
    fun `a long text keeps its tree, so the schema key of the document still decides`() {
        SchemaTestRefs.schemaFile(cache, "s.json", nameSchema)
        val members = (1..2000).joinToString(",") { "\"k$it\": 1" }
        val text = "{\"${'$'}schema\": \"./s.json\", $members, \"na\": 1}"

        assertEquals(listOf("name"), labels(cache.resolve("d.json"), text, text.lastIndexOf("na") + 2))
    }

    @Test
    fun `the document at the caret narrows the branches of a oneOf by its discriminator`() {
        SchemaTestRefs.schemaFile(
            cache,
            "s.json",
            """
            {"oneOf": [
              {"properties": {"type": {"const": "a"}, "x": {}}, "required": ["type"]},
              {"properties": {"type": {"const": "b"}, "y": {}}, "required": ["type"]}
            ]}
            """.trimIndent(),
        )
        val text = "type: b\n---\n# yaml-language-server: \$schema=./s.json\ntype: a\nna: 1\n"

        val offered = labels(cache.resolve("m.yaml"), text, text.lastIndexOf("na") + 2)

        assertEquals(listOf("x"), offered)
    }

    @Test
    fun `a started key in invalid json still completes from the schema key of the document`() {
        SchemaTestRefs.schemaFile(cache, "s.json", nameSchema)
        val file = cache.resolve("d.json")
        val started = "{\"${'$'}schema\": \"./s.json\", \"na\"}"
        val empty = "{\"${'$'}schema\": \"./s.json\", \"\"}"

        assertEquals(listOf("name"), labels(file, started, started.indexOf("na") + 2))
        assertEquals(listOf("name"), labels(file, empty, empty.lastIndexOf('"')))
    }

    @Test
    fun `a deployment with a half typed key under spec completes the spec keys`() {
        val text = "apiVersion: apps/v1\nkind: Deployment\nspec:\n  replicas: 1\n  te"

        val offered = labels(cache.resolve("d.yaml"), text, text.length)

        assertTrue("template" in offered && "selector" in offered, offered.toString())
    }

    @Test
    fun `a manifest with an error behind the caret completes from the kind of the caret's document`() {
        val first = "apiVersion: apps/v1\nkind: Deployment\n---\n"
        val text = first + "apiVersion: v1\nkind: Service\nspec:\n  type: ClusterIP\n  po\n  x: [\n"

        val offered = labels(cache.resolve("m.yaml"), text, text.indexOf("po") + 2)

        assertTrue("ports" in offered && "replicas" !in offered, offered.toString())
    }

    @Test
    fun `a long yaml text keeps its tree, so the schema key of the document still decides`() {
        SchemaTestRefs.schemaFile(cache, "s.json", nameSchema)
        val keys = (1..2000).joinToString("") { "k$it: 1\n" }
        val text = "\$schema: ./s.json\n${keys}na: 1\n"

        assertEquals(listOf("name"), labels(cache.resolve("d.yaml"), text, text.lastIndexOf("na") + 2))
    }

    @Test
    fun `a yaml document with a schema key completes from it`() {
        SchemaTestRefs.schemaFile(cache, "s.json", nameSchema)
        val text = "\$schema: ./s.json\nna: 1\n"

        assertEquals(listOf("name"), labels(cache.resolve("d.yaml"), text, text.lastIndexOf("na") + 2))
    }
}
