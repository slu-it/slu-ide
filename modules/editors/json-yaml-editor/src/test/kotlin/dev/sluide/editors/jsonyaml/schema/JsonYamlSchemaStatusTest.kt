package dev.sluide.editors.jsonyaml.schema

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.SourceStatus
import dev.sluide.editors.intelligence.StatusAction
import dev.sluide.jsonschema.DownloadResult
import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaChoice
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.Node
import javafx.scene.control.MenuItem
import javafx.util.Subscription
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The status label, tooltip, menu and banner of JSON and YAML editors, for each case. */
class JsonYamlSchemaStatusTest {
    @TempDir
    lateinit var cache: Path

    private val refreshed = CopyOnWriteArrayList<Path>()
    private val downloads = CopyOnWriteArrayList<SchemaRef>()
    private var gate = CountDownLatch(0)
    private var outcome = DownloadResult(true, "Downloaded the schema from example.invalid (1 file).", 1)

    private val schemas by lazy {
        val store = SchemaStore(cache.resolve("cache"))
        JsonSchemas(store, SchemaCatalog(), InMemorySchemaChoices(), SchemaTestRefs.copies()) { ref, _ ->
            downloads.add(ref)
            gate.await(10, TimeUnit.SECONDS)
            outcome
        }
    }

    private fun source(
        more: (Path, List<SchemaRef>, SchemaChoice?) -> List<StatusAction> = { _, _, _ -> emptyList() },
    ) = JsonYamlSchemaStatus(schemas, { null }, { refreshed.add(it) }, more)

    private fun status(
        name: String,
        text: String,
        source: JsonYamlSchemaStatus = source(),
    ): SourceStatus? = source.status(cache.resolve(name), text) { false }

    private class Editor : ExtensibleCodeEditor {
        override val file = SimpleObjectProperty(Path.of("x"))
        override val text = ""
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

    private fun SourceStatus.action(label: String): StatusAction = actions.single { it.label == label }

    private val unavailable = """{"${'$'}schema": "https://example.invalid/s.json"}"""

    @Test
    fun `one schema shows its name, where it comes from and the menu without a banner`() {
        val status = assertNotNull(status("package.json", "{}"))

        assertEquals("Schema: package.json", status.label)
        assertTrue("bundled" in status.tooltip.orEmpty(), status.tooltip)
        assertEquals(listOf("No Schema"), status.actions.map { it.label })
        assertNull(status.banner)
    }

    @Test
    fun `several schemas show the first name and how many more, the tooltip lists all`() {
        val service = "apiVersion: v1\nkind: Service\n"
        val text = "apiVersion: apps/v1\nkind: Deployment\n---\n$service---\n$service"

        val status = assertNotNull(status("k.yaml", text))

        assertEquals("Schema: Deployment (apps/v1) +1", status.label)
        val lines = status.tooltip.orEmpty().lines()
        assertEquals(2, lines.size, status.tooltip)
        assertTrue(lines[0].startsWith("Deployment (apps/v1)") && "bundled" in lines[0], lines[0])
        assertTrue(lines[1].startsWith("Service (v1)"), lines[1])
    }

    @Test
    fun `no schema and no choice is no status`() {
        assertNull(status("other.json", "{}"))
    }

    @Test
    fun `a local schema file shows its file name only`() {
        cache.resolve("s.json").writeText("{}")

        val status = assertNotNull(status("d.json", """{"${'$'}schema": "./s.json"}"""))

        assertEquals("Schema: s.json", status.label)
        assertEquals("s.json (local file)", status.tooltip)
    }

    @Test
    fun `a schema that is not downloaded offers the download on its host, never its address`() {
        val status = assertNotNull(status("x.json", unavailable))

        assertTrue("not downloaded" in status.tooltip.orEmpty(), status.tooltip)
        val banner = assertNotNull(status.banner)
        assertTrue(banner.message.matches(Regex("The JSON Schema for .+ is on example\\.invalid\\.")), banner.message)
        assertFalse("https://" in banner.message || "s.json" in banner.message.substringAfter("is on"), banner.message)
        assertEquals(listOf("Download", "No Schema"), banner.actions.map { it.label })
    }

    @Test
    fun `a text over the limit says it was not checked`() {
        val text = "{}" + " ".repeat(SCHEMA_TEXT_LIMIT)

        val status = assertNotNull(status("package.json", text))

        assertEquals("Schema: package.json (not checked: file too large)", status.label)
    }

    @Test
    fun `No Schema sets the choice and refreshes, then only Use Automatic is offered, which removes it`() {
        val file = cache.resolve("package.json")
        val first = assertNotNull(status("package.json", "{}"))

        first.action("No Schema").run(Editor())

        assertEquals(SchemaChoice(null), schemas.choices[file])
        assertEquals(listOf(file), refreshed.toList())
        val off = assertNotNull(status("package.json", "{}"))
        assertEquals("Schema: none", off.label)
        assertEquals(listOf("Use Automatic"), off.actions.map { it.label })

        off.action("Use Automatic").run(Editor())

        assertNull(schemas.choices[file])
        assertEquals(listOf(file, file), refreshed.toList())
    }

    @Test
    fun `a chosen schema is shown and Use Automatic is offered next to No Schema`() {
        val file = cache.resolve("other.json")
        schemas.choices.set(file, SchemaChoice(schemas.catalog.kubernetesKinds().first()))

        val status = assertNotNull(status("other.json", "{}"))

        assertEquals("Schema: ${schemas.catalog.kubernetesKinds().first().name}", status.label)
        assertEquals(listOf("No Schema", "Use Automatic"), status.actions.map { it.label })
    }

    @Test
    fun `more actions come before the others`() {
        val more = StatusAction("Choose Schema…") {}

        val status = assertNotNull(status("package.json", "{}", source { _, _, _ -> listOf(more) }))

        assertEquals(listOf("Choose Schema…", "No Schema"), status.actions.map { it.label })
    }

    @Test
    fun `more actions get the choice of the file as the run read it`() {
        val file = cache.resolve("package.json")
        schemas.choices.set(file, SchemaChoice(null))
        val seen = CopyOnWriteArrayList<SchemaChoice?>()

        status("package.json", "{}", source { _, _, choice -> seen.add(choice).let { emptyList() } })

        assertEquals(listOf<SchemaChoice?>(SchemaChoice(null)), seen.toList())
    }

    @Test
    fun `a status run reads the choice of the file once`() {
        val counting =
            object : SchemaChoices by InMemorySchemaChoices() {
                val reads =
                    java.util.concurrent.atomic
                        .AtomicInteger()
                private val inner = InMemorySchemaChoices()

                override fun get(file: Path): SchemaChoice? = inner[file].also { reads.incrementAndGet() }

                override fun set(
                    file: Path,
                    choice: SchemaChoice?,
                ) = inner.set(file, choice)
            }
        val own =
            JsonSchemas(SchemaStore(cache.resolve("c3")), SchemaCatalog(), counting, SchemaTestRefs.copies()) { _, _ ->
                DownloadResult(true, "")
            }
        val source = JsonYamlSchemaStatus(own, { null }, { }, { _, _, _ -> emptyList() })

        source.status(cache.resolve("package.json"), "{\"name\": 5}") { false }
        assertEquals(1, counting.reads.get(), "with a tree")
        source.status(cache.resolve("package.json"), "{\"name\": ") { false }
        assertEquals(2, counting.reads.get(), "without a tree, one more run, one more read")
    }

    @Test
    fun `Download runs, the banner says so without buttons, and a failure shows its message with Retry`() {
        val file = cache.resolve("x.json")
        var release = CountDownLatch(1)
        outcome = DownloadResult(false, "Could not reach example.invalid.")
        val blocking =
            JsonSchemas(
                SchemaStore(cache.resolve("c2")),
                SchemaCatalog(),
                InMemorySchemaChoices(),
                SchemaTestRefs.copies(),
            ) { ref, _ ->
                downloads.add(ref)
                release.await(10, TimeUnit.SECONDS)
                outcome
            }
        val source = JsonYamlSchemaStatus(blocking, { null }, { refreshed.add(it) })
        val banner = assertNotNull(source.status(file, unavailable) { false }?.banner)

        banner.actions.single { it.label == "Download" }.run(Editor())

        assertEquals(1, refreshed.size, "the banner is refreshed at once")
        val running = assertNotNull(source.status(file, unavailable) { false }?.banner)
        assertTrue(running.message.matches(Regex("Downloading the JSON Schema for .+…")), running.message)
        assertEquals(emptyList(), running.actions)

        release.countDown()
        eventually { assertEquals(2, refreshed.size) }
        val failed = assertNotNull(source.status(file, unavailable) { false }?.banner)
        assertEquals("Could not reach example.invalid.", failed.message)
        assertEquals(listOf("Retry"), failed.actions.map { it.label })

        release = CountDownLatch(1) // the retry waits too, so the banner can be seen while it runs
        failed.actions.single().run(Editor())

        assertTrue(
            source
                .status(file, unavailable) { false }
                ?.banner
                ?.message
                .orEmpty()
                .startsWith("Downloading"),
        )
        eventually { assertEquals(2, downloads.size) }
    }

    @Test
    fun `a finished download leaves no state, so the banner offers it again if the schema is still missing`() {
        val file = cache.resolve("x.json")
        val source = source()
        source
            .status(file, unavailable) { false }!!
            .banner!!
            .actions
            .first()
            .run(Editor())

        eventually { assertEquals(2, refreshed.size) }

        assertEquals(
            "Download",
            source
                .status(file, unavailable) { false }!!
                .banner!!
                .actions
                .first()
                .label,
        )
    }

    private fun eventually(check: () -> Unit) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (true) {
            try {
                return check()
            } catch (failure: AssertionError) {
                if (System.nanoTime() > deadline) throw failure
                Thread.sleep(20) // a poll with a deadline: the download ends on another thread
            }
        }
    }

    private fun chooseRemote(
        name: String,
        url: String? = SchemaTestRefs.notAvailable.url,
    ): Path {
        val file = cache.resolve(name)
        val ref = SchemaTestRefs.notAvailable.copy(url = url)
        schemas.choices.set(file, SchemaChoice(ref))
        return file
    }

    @Test
    fun `the banner and the tooltip name the schema, and while it downloads the banner says so by its name`() {
        val file = chooseRemote("x.json")
        val source = source()

        val status = assertNotNull(source.status(file, "{}") { false })

        assertEquals("Remote X (not downloaded)", status.tooltip)
        val banner = assertNotNull(status.banner)
        assertEquals("The JSON Schema for Remote X is on example.invalid.", banner.message)
        gate = CountDownLatch(1)
        banner.actions.first { it.label == "Download" }.run(Editor())

        val running = assertNotNull(source.status(file, "{}") { false }?.banner)
        assertEquals("Downloading the JSON Schema for Remote X…", running.message)
        gate.countDown()
    }

    @Test
    fun `the No Schema button of the banner turns schemas off for the file and refreshes`() {
        val file = chooseRemote("x.json")
        val banner = assertNotNull(source().status(file, "{}") { false }?.banner)

        banner.actions.single { it.label == "No Schema" }.run(Editor())

        assertEquals(SchemaChoice(null), schemas.choices[file])
        assertEquals(listOf(file), refreshed.toList())
    }

    @ParameterizedTest
    @ValueSource(strings = ["::bad", "relative/path", "mailto:x"])
    fun `an address without a host is offered as a remote host, never as itself`(url: String) {
        val file = chooseRemote("x.json", url)

        val banner = assertNotNull(source().status(file, "{}") { false }?.banner)

        assertEquals("The JSON Schema for Remote X is on the server.", banner.message)
    }

    @Test
    fun `a schema without an address is offered on a remote host`() {
        val file = chooseRemote("x.json", null)

        val banner = assertNotNull(source().status(file, "{}") { false }?.banner)

        assertEquals("The JSON Schema for Remote X is on the server.", banner.message)
    }

    @Test
    fun `a text of exactly the limit is checked, one character more is not and has no tree for its own schema key`() {
        SchemaTestRefs.schemaFile(cache, "s.json", "{}")
        val file = cache.resolve("d.json")
        val text = """{"${'$'}schema": "./s.json"}"""

        val atLimit = status("d.json", text + " ".repeat(SCHEMA_TEXT_LIMIT - text.length))
        assertEquals("Schema: s.json", atLimit?.label)

        // too large to read the tree: the file's name decides, and d.json has no schema
        assertNull(source().status(file, text + " ".repeat(SCHEMA_TEXT_LIMIT - text.length + 1)) { false })
    }

    @Test
    fun `a local schema path outside the folder of the file needs the project folder, with or without a tree`() {
        SchemaTestRefs.schemaFile(cache, "s.json", "{}")
        val sub = cache.resolve("sub").also { it.toFile().mkdirs() }
        val json = sub.resolve("d.json")
        val yaml = sub.resolve("d.yaml")
        val jsonText = """{"${'$'}schema": "../s.json"}"""
        val yamlText = "# yaml-language-server: \$schema=../s.json\na: [\n"
        val inProject = JsonYamlSchemaStatus(schemas, { cache }, { refreshed.add(it) })

        assertNull(source().status(json, jsonText) { false })
        assertNull(source().status(yaml, yamlText) { false })
        assertEquals("Schema: s.json", inProject.status(json, jsonText) { false }?.label)
        assertEquals("Schema: s.json", inProject.status(yaml, yamlText) { false }?.label)
    }

    @Test
    fun `the label and the banner stay while the text is invalid`() {
        SchemaTestRefs.schemaFile(cache, "s.json", "{}")
        val local = status("d.json", "{\"${'$'}schema\": \"./s.json\", \"na\"}")
        val remote = status("r.json", "{\"${'$'}schema\": \"https://example.invalid/s.json\", \"na\"}")
        val manifest = status("d.yaml", "apiVersion: apps/v1\nkind: Deployment\nspec:\n  replicas: 1\n  te")

        assertEquals("Schema: s.json", local?.label)
        assertNotNull(remote?.banner)
        assertEquals("Schema: Deployment (apps/v1)", manifest?.label)
    }

    @Test
    fun `a yaml document names its schema by a schema key, which only the tree reads`() {
        SchemaTestRefs.schemaFile(cache, "s.json", "{}")

        val status = status("d.yaml", "\$schema: ./s.json\na: 1\n")

        assertEquals("Schema: s.json", status?.label)
    }

    @Test
    fun `a json lines file has no status, also while it is read without a tree`() {
        SchemaTestRefs.schemaFile(cache, "s.json", "{}")

        assertNull(status("x.jsonl", "{\"${'$'}schema\": \"./s.json\"}\n"))
    }

    @Test
    fun `a text too large to read still finds the modeline, within the project folder`() {
        SchemaTestRefs.schemaFile(cache, "s.json", "{}")
        val sub = cache.resolve("sub").also { it.toFile().mkdirs() }
        val text = "# yaml-language-server: \$schema=../s.json\n" + " ".repeat(SCHEMA_TEXT_LIMIT)
        val inProject = JsonYamlSchemaStatus(schemas, { cache }, { refreshed.add(it) })

        assertNull(source().status(sub.resolve("d.yaml"), text) { false })
        val label = inProject.status(sub.resolve("d.yaml"), text) { false }?.label
        assertEquals("Schema: s.json (not checked: file too large)", label)
    }
}
