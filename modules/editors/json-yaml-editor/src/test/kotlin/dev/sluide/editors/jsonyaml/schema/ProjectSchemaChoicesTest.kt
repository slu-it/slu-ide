package dev.sluide.editors.jsonyaml.schema

import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaChoice
import dev.sluide.projectdata.ProjectDataStore
import org.junit.jupiter.api.io.TempDir
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The choices kept in the project's data: what is written, what is read back, and which project a file has. */
class ProjectSchemaChoicesTest {
    @TempDir
    lateinit var home: Path

    private val catalog = SchemaCatalog()
    private val packageJson = catalog.entries().first { it.name == "package.json" }
    private val deployment = catalog.kubernetesKinds().first { it.name.startsWith("Deployment") }

    private val projectsDir get() = home.resolve("projects")
    private val sharedFile get() = home.resolve("shared.json")
    private val project get() = home.resolve("proj").also { it.createDirectories() }

    private fun dataStore() = ProjectDataStore(projectsDir, sharedFile, emptyList())

    private fun choices(store: ProjectDataStore = dataStore()) =
        ProjectSchemaChoices(store, catalog).also { it.addProjectFolder { project } }

    @Test
    fun `a choice of a file in a project survives a new instance over the same folder`() {
        val file = project.resolve("package.json")
        choices().set(file, SchemaChoice(packageJson))

        assertEquals(SchemaChoice(packageJson), choices()[file])
    }

    @Test
    fun `a Kubernetes kind is read back by its id`() {
        val file = project.resolve("d.yaml")
        choices().set(file, SchemaChoice(deployment))

        assertEquals(SchemaChoice(deployment), choices()[file])
    }

    @Test
    fun `a choice of no schema is kept as none, Use Automatic removes the entry`() {
        val file = project.resolve("package.json")
        val store = dataStore()
        val choices = choices(store)

        choices.set(file, SchemaChoice(null))
        assertEquals(SchemaChoice(null), choices(store)[file])
        assertEquals(
            true,
            store
                .fileData(file, project)
                ?.get("jsonSchema")
                ?.get("none")
                ?.booleanValue(),
        )

        choices.set(file, null)
        assertNull(choices(store)[file])
        assertNull(store.fileData(file, project), "the store dropped the empty entry")
    }

    @Test
    fun `an id the catalog does not know is no choice and stays in the file`() {
        val file = project.resolve("package.json")
        val store = dataStore()
        store.updateFileData(file, project) { it.putObject("jsonSchema").put("id", "catalog:No Such Schema") }

        assertNull(choices(store)[file])
        assertEquals(
            "catalog:No Such Schema",
            store
                .fileData(file, project)
                ?.get("jsonSchema")
                ?.get("id")
                ?.stringValue(),
        )
    }

    @Test
    fun `a malformed or empty field is no choice, a none that is false does not hide the id`() {
        val file = project.resolve("package.json")
        val store = dataStore()
        val choices = choices(store)

        fun field(change: (tools.jackson.databind.node.ObjectNode) -> Unit) {
            choices.forgetUnder(file)
            store.updateFileData(file, project) { data ->
                data.removeAll()
                data.put("other", 1)
                change(data)
            }
        }

        field { }
        assertNull(choices[file], "no field")
        field { it.put("jsonSchema", 5) }
        assertNull(choices[file], "a number")
        field { it.putObject("jsonSchema").put("other", "x") }
        assertNull(choices[file], "neither id nor none")
        field { it.putObject("jsonSchema").put("none", "true") }
        assertNull(choices[file], "none as text")
        field { it.putObject("jsonSchema").put("none", false) }
        assertNull(choices[file], "none that is false")
        field { it.putObject("jsonSchema").put("id", 5) }
        assertNull(choices[file], "an id that is a number")
        field { it.putObject("jsonSchema").put("none", false).put("id", packageJson.id) }
        assertEquals(SchemaChoice(packageJson), choices[file], "none: false leaves the id")
        field { it.putObject("jsonSchema").put("none", true).put("id", packageJson.id) }
        assertEquals(SchemaChoice(null), choices[file], "none wins")
    }

    @Test
    fun `a file outside every registered folder keeps its choice in memory and writes nothing`() {
        val outside = home.resolve("elsewhere/package.json")
        val choices = choices()

        choices.set(outside, SchemaChoice(packageJson))

        assertEquals(SchemaChoice(packageJson), choices[outside])
        assertFalse(sharedFile.exists(), "the shared file is not written")
        assertTrue(!projectsDir.exists() || projectsDir.listDirectoryEntries().isEmpty(), "no project file either")
        assertNull(choices(dataStore())[outside], "a new instance does not know it")

        choices.set(outside, null)
        assertNull(choices[outside], "Use Automatic forgets it")
    }

    @Test
    fun `the deepest registered folder holds the choice`() {
        val inner = project.resolve("inner").also { it.createDirectories() }
        val store = dataStore()
        val choices = choices(store)
        choices.addProjectFolder { inner }
        val file = inner.resolve("package.json")

        choices.set(file, SchemaChoice(packageJson))

        assertNotNull(store.fileData(file, inner))
        assertNull(store.fileData(file, project))
        assertEquals(SchemaChoice(packageJson), choices[file])
    }

    @Test
    fun `the deepest folder wins whichever was registered first`() {
        val inner = project.resolve("inner").also { it.createDirectories() }
        val store = dataStore()
        val choices = ProjectSchemaChoices(store, catalog)
        choices.addProjectFolder { inner }
        choices.addProjectFolder { project }
        val file = inner.resolve("package.json")

        choices.set(file, SchemaChoice(packageJson))

        assertNotNull(store.fileData(file, inner))
        assertNull(store.fileData(file, project))
    }

    @Test
    fun `a folder that is nowhere yet does not count`() {
        val store = dataStore()
        val choices = ProjectSchemaChoices(store, catalog)
        choices.addProjectFolder { null }
        val file = project.resolve("package.json")

        choices.set(file, SchemaChoice(packageJson))

        assertNull(store.fileData(file, project))
        assertEquals(SchemaChoice(packageJson), choices[file])
    }

    @Test
    fun `a closed folder handle stops counting`() {
        val store = dataStore()
        val choices = ProjectSchemaChoices(store, catalog)
        val handle = choices.addProjectFolder { project }
        val file = project.resolve("package.json")
        handle.close()

        choices.set(file, SchemaChoice(packageJson))

        assertNull(store.fileData(file, project))
        assertEquals(SchemaChoice(packageJson), choices[file])
    }

    @Test
    fun `each set tells the listeners with the file until the handle is closed`() {
        val choices = choices()
        val told = CopyOnWriteArrayList<Path>()
        val handle = choices.addListener { told.add(it) }
        val inside = project.resolve("a.json")
        val outside = home.resolve("b.json")

        choices.set(inside, SchemaChoice(packageJson))
        choices.set(outside, null)
        assertEquals(listOf(inside, outside), told.toList())

        handle.close()
        choices.set(inside, null)
        assertEquals(2, told.size)
    }

    @Test
    fun `the project file stores the id as plain text`() {
        val file = project.resolve("package.json")
        choices().set(file, SchemaChoice(packageJson))

        val text =
            projectsDir
                .listDirectoryEntries()
                .single()
                .toFile()
                .readText()
        val tree = JsonMapper().readTree(text)
        assertEquals(
            "catalog:package.json",
            tree
                .get("files")
                .values()
                .single()
                .get("jsonSchema")
                .get("id")
                .stringValue(),
        )
    }

    @Test
    fun `a choice is read from the store once, what changes behind it is seen after forgetUnder`() {
        val file = project.resolve("package.json")
        val other = dataStore()
        val choices = choices()
        assertNull(choices[file], "nothing stored is remembered too")
        other.updateFileData(file, project) { it.putObject("jsonSchema").put("id", packageJson.id) }

        assertNull(choices[file], "the store is not asked again")
        choices.forgetUnder(file)
        assertEquals(SchemaChoice(packageJson), choices[file])

        other.updateFileData(file, project) { it.putObject("jsonSchema").put("none", true) }
        assertEquals(SchemaChoice(packageJson), choices[file], "a choice that was read stays")
        choices.forgetUnder(project)
        assertEquals(SchemaChoice(null), choices[file], "forgetting a folder forgets the files under it")
    }

    @Test
    fun `the store is read once for a file however often it is asked and again after forgetting it`() {
        val file = project.resolve("package.json")
        val reads =
            java.util.concurrent.atomic
                .AtomicInteger()
        val choices = ProjectSchemaChoices(dataStore(), catalog) { reads.incrementAndGet() }
        choices.addProjectFolder { project }

        repeat(3) { choices[file] }
        assertEquals(1, reads.get())

        choices.forgetUnder(file)
        choices[file]
        assertEquals(2, reads.get())
    }

    @Test
    fun `a choice that was set is remembered without asking the store again`() {
        val file = project.resolve("package.json")
        val other = dataStore()
        val choices = choices()
        choices.set(file, SchemaChoice(packageJson))

        other.updateFileData(file, project) { it.putObject("jsonSchema").put("none", true) }

        assertEquals(SchemaChoice(packageJson), choices[file])
        choices.set(file, null)
        other.updateFileData(file, project) { it.putObject("jsonSchema").put("none", true) }
        assertNull(choices[file], "Use Automatic is remembered too")
    }

    @Test
    fun `what was read for the outer project does not hide the choice of an inner project that opens later`() {
        val inner = project.resolve("inner").also { it.createDirectories() }
        val file = inner.resolve("x.json")
        val store = dataStore()
        val choices = choices(store)
        assertNull(choices[file], "read in the window of the outer project")
        store.updateFileData(file, inner) { it.putObject("jsonSchema").put("id", packageJson.id) }

        choices.addProjectFolder { inner }

        assertEquals(SchemaChoice(packageJson), choices[file])
    }

    @Test
    fun `a read that was slow never overwrites a choice set meanwhile`() {
        val file = project.resolve("package.json")
        val reading = CountDownLatch(1)
        val release = CountDownLatch(1)
        val choices =
            ProjectSchemaChoices(dataStore(), catalog) {
                reading.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        choices.addProjectFolder { project }
        val read = CompletableFuture.supplyAsync { choices[file] }
        assertTrue(reading.await(10, TimeUnit.SECONDS), "the read is in the store")

        choices.set(file, SchemaChoice(packageJson))
        release.countDown()

        assertEquals(
            SchemaChoice(packageJson),
            read.get(10, TimeUnit.SECONDS),
            "the slow read answers with the newer choice",
        )
        assertEquals(SchemaChoice(packageJson), choices[file], "and the set choice stays")
    }

    @Test
    fun `forgetting a file leaves the others remembered`() {
        val first = project.resolve("a.json")
        val second = project.resolve("b.json")
        val other = dataStore()
        val choices = choices()
        assertNull(choices[first])
        assertNull(choices[second])
        other.updateFileData(first, project) { it.putObject("jsonSchema").put("none", true) }
        other.updateFileData(second, project) { it.putObject("jsonSchema").put("none", true) }

        choices.forgetUnder(first)

        assertEquals(SchemaChoice(null), choices[first])
        assertNull(choices[second])
    }

    @Test
    fun `after the explorer moves a file the new path has the choice and the old none`() {
        val from = project.resolve("old.json")
        val to = project.resolve("new.json")
        val store = dataStore()
        val choices = choices(store)
        choices.set(from, SchemaChoice(packageJson))
        assertEquals(SchemaChoice(packageJson), choices[from])
        assertNull(choices[to])

        store.moved(from, to, project)
        choices.forgetUnder(from)
        choices.forgetUnder(to)

        assertEquals(SchemaChoice(packageJson), choices[to])
        assertNull(choices[from])
    }

    @Test
    fun `after the explorer deletes a file its choice is gone`() {
        val file = project.resolve("gone.json")
        val store = dataStore()
        val choices = choices(store)
        choices.set(file, SchemaChoice(packageJson))
        assertEquals(SchemaChoice(packageJson), choices[file])

        store.deleted(file, project)
        choices.forgetUnder(file)

        assertNull(choices[file])
    }
}
