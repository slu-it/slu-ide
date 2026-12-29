package dev.sluide.mcp

import dev.sluide.projectdata.ProjectDataStore
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class McpProjectSettingsTest {
    @TempDir
    lateinit var dir: Path

    private lateinit var store: ProjectDataStore
    private lateinit var settings: McpProjectSettings
    private val project: Path by lazy { dir.resolve("app") }

    @BeforeEach
    fun setUp() {
        store = ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList())
        settings = McpProjectSettings(store)
    }

    private fun seed(
        mcp: String,
        folder: Path = project,
    ) {
        assertTrue(store.update(folder) { it.set("mcp", testMapper.readTree(mcp)) })
    }

    private fun stored() = store.read(project)?.get("mcp")

    @Test
    fun `nothing stored is on with no port`() {
        assertEquals(McpSettings(port = null, enabled = true), settings.read(project))
    }

    @Test
    fun `port and switch make a round trip`() {
        assertTrue(settings.write(project, McpSettings(28712, enabled = false)))

        assertEquals(McpSettings(28712, enabled = false), McpProjectSettings(store).read(project))
        assertEquals(json("""{"port":28712,"enabled":false}"""), stored())
    }

    @Test
    fun `enabled is written only when false`() {
        settings.write(project, McpSettings(28712, enabled = false))

        settings.write(project, McpSettings(28712, enabled = true))

        assertEquals(json("""{"port":28712}"""), stored())
    }

    @Test
    fun `the defaults drop the field`() {
        settings.write(project, McpSettings(28712, enabled = false))

        settings.write(project, McpSettings())

        assertNull(stored())
        assertFalse(store.read(project)!!.has("mcp"))
    }

    @Test
    fun `unknown fields are kept`() {
        seed("""{"future":"x","port":1}""")

        settings.write(project, McpSettings(28712))

        assertEquals(json("""{"future":"x","port":28712}"""), stored())
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            """{"port":80}""",
            """{"port":1023}""",
            """{"port":65536}""",
            """{"port":"28712"}""",
            """{"port":28712.5}""",
            """{"port":4294995808}""",
            """{"enabled":"false"}""",
            """{"enabled":0}""",
            """[1]""",
            """"off"""",
        ],
    )
    fun `an unusable value is the default`(mcp: String) {
        seed(mcp)

        assertEquals(McpSettings(), settings.read(project))
    }

    @ParameterizedTest
    @ValueSource(ints = [1024, 65535])
    fun `the lowest and highest ports are read`(port: Int) {
        seed("""{"port":$port}""")

        assertEquals(port, settings.read(project).port)
    }

    @Test
    fun `a stored true is on`() {
        seed("""{"enabled":true}""")

        assertEquals(McpSettings(enabled = true), settings.read(project))
    }

    @Test
    fun `a value that is no object is replaced on write`() {
        seed("""[1]""")

        settings.write(project, McpSettings(28712))

        assertEquals(json("""{"port":28712}"""), stored())
    }

    @Test
    fun `a write the store refuses is reported`() {
        Files.createDirectories(dir.resolve("projects")).resolve("newer.json").writeText(
            """{"version":2,"path":"${project.toAbsolutePath()}"}""",
        )

        assertFalse(settings.write(project, McpSettings(28712)))
    }

    @Test
    fun `the ports of other projects, not of this one`() {
        seed("""{"port":28700}""")
        seed("""{"port":28701}""", dir.resolve("b"))
        seed("""{"port":28702,"enabled":false}""", dir.resolve("c"))
        seed("""{}""", dir.resolve("d"))
        dir.resolve("app").createDirectories()

        assertEquals(setOf(28701, 28702), settings.portsOfOthers(dir.resolve("x/../app")))
    }
}
