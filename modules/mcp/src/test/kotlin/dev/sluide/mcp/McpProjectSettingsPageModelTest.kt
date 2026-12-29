package dev.sluide.mcp

import dev.sluide.projectdata.ProjectDataStore
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class McpProjectSettingsPageModelTest {
    @TempDir
    lateinit var dir: Path

    private val project: Path by lazy { dir.resolve("app") }
    private val store by lazy {
        ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList())
    }
    private val settings by lazy { McpProjectSettings(store) }
    private val changed = mutableListOf<Path>()
    private val model by lazy { McpProjectSettingsPageModel(settings) { changed.add(it) } }

    @Test
    fun `nothing stored loads as on with an empty port`() {
        model.load(project)

        assertTrue(model.enabled.get())
        assertEquals("", model.port.get())
        assertEquals("", model.error.get())
    }

    @Test
    fun `stored values are loaded and a reload drops edits`() {
        settings.write(project, McpSettings(28712, enabled = false))
        model.load(project)
        model.enabled.set(true)
        model.port.set("9")

        model.load(project)

        assertEquals(false, model.enabled.get())
        assertEquals("28712", model.port.get())
        assertEquals("", model.error.get())
    }

    @Test
    fun `applying unchanged values writes nothing and tells nobody`() {
        model.load(project)

        model.apply(project)

        assertNull(store.read(project))
        assertEquals(emptyList(), changed)
    }

    @Test
    fun `changes are stored, then announced, once`() {
        model.load(project)
        model.port.set(" 30000 ")
        model.enabled.set(false)

        model.apply(project)
        model.apply(project)

        assertEquals(McpSettings(30000, enabled = false), settings.read(project))
        assertEquals(listOf(project), changed)
    }

    @Test
    fun `clearing the port goes back to picking it`() {
        settings.write(project, McpSettings(28712))
        model.load(project)
        model.port.set("")

        model.apply(project)

        assertNull(settings.read(project).port)
        assertEquals(listOf(project), changed)
    }

    @Test
    fun `a port stored since the page was loaded stays, when the page's port was not changed`() {
        model.load(project)
        // The first session picks a port while the dialog is open.
        settings.write(project, McpSettings(28712))
        model.enabled.set(false)

        model.apply(project)

        assertEquals(McpSettings(28712, enabled = false), settings.read(project))

        // The field still shows no port, which is still no change of it.
        model.enabled.set(true)
        model.apply(project)

        assertEquals(McpSettings(28712), settings.read(project))
        assertEquals(listOf(project, project), changed)
    }

    @ParameterizedTest
    @ValueSource(strings = ["1023", "65536", "abc", "28712.5", "-1", "99999999999"])
    fun `an invalid port shows an error and stores nothing`(text: String) {
        model.load(project)
        model.enabled.set(false)
        model.port.set(text)

        val failure = assertFailsWith<IOException> { model.apply(project) }

        assertEquals("The port must be a number from 1024 to 65535.", failure.message)
        assertEquals("The port must be a number from 1024 to 65535.", model.error.get())
        assertNull(store.read(project))
        assertEquals(emptyList(), changed)
    }

    @ParameterizedTest
    @ValueSource(strings = ["1024", "65535", "", "  "])
    fun `a valid or empty port has no error`(text: String) {
        model.load(project)
        model.port.set("x")

        model.port.set(text)

        assertEquals("", model.error.get())
    }

    @Test
    fun `a write the store refuses is reported and tells nobody`() {
        Files.createDirectories(dir.resolve("projects")).resolve("newer.json").writeText(
            """{"version":2,"path":"${project.toAbsolutePath()}"}""",
        )
        model.load(project)
        model.enabled.set(false)

        assertFailsWith<IOException> { model.apply(project) }

        assertEquals(emptyList(), changed)
    }
}
