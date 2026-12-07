package dev.sluide.editors.markdown.editing.images

import dev.sluide.projectdata.ProjectDataStore
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RememberedImageFolderTest {
    @TempDir
    lateinit var dir: Path

    private lateinit var store: ProjectDataStore
    private lateinit var project: Path

    @BeforeEach
    fun setUp() {
        store = ProjectDataStore(dir.resolve("data"), dir.resolve("shared.json"), emptyList())
        project = Files.createDirectory(dir.resolve("proj"))
    }

    @Test
    fun `nothing is remembered at first`() {
        assertNull(RememberedImageFolder(store).recall(project))
    }

    @Test
    fun `a remembered folder comes back resolved against the project, from a new instance`() {
        RememberedImageFolder(store).remember(project, project.resolve("docs/img"))
        assertEquals(project.resolve("docs/img"), RememberedImageFolder(store).recall(project))
    }

    @Test
    fun `it is stored relative with slashes under markdownEditing and keeps other fields`() {
        store.update(project) { it.put("other", 1) }
        RememberedImageFolder(store).remember(project, project.resolve("docs/img"))
        val data = checkNotNull(store.read(project))
        assertEquals("docs/img", data.get("markdownEditing").get("imageFolder").stringValue())
        assertEquals(1, data.get("other").intValue())
    }

    @Test
    fun `the project folder itself is a dot`() {
        RememberedImageFolder(store).remember(project, project)
        assertEquals(".", checkNotNull(store.read(project)).get("markdownEditing").get("imageFolder").stringValue())
        assertEquals(project, RememberedImageFolder(store).recall(project))
    }

    @Test
    fun `a folder outside the project is not remembered`() {
        RememberedImageFolder(store).remember(project, dir.resolve("elsewhere"))
        assertNull(RememberedImageFolder(store).recall(project))
        assertNull(store.read(project)?.get("markdownEditing"), "nothing is stored either")
    }

    @Test
    fun `a stored value that leaves the project or is no text is ignored`() {
        store.update(project) { it.putObject("markdownEditing").put("imageFolder", "../../etc") }
        assertNull(RememberedImageFolder(store).recall(project))
        store.update(project) { it.putObject("markdownEditing").put("imageFolder", 5) }
        assertNull(RememberedImageFolder(store).recall(project))
    }

    @Test
    fun `a field without the folder, or of another shape, gives none and is replaced when remembering`() {
        store.update(project) { it.putObject("markdownEditing").put("other", "x") }
        assertNull(RememberedImageFolder(store).recall(project))
        store.update(project) { it.put("markdownEditing", "text") }
        assertNull(RememberedImageFolder(store).recall(project))

        RememberedImageFolder(store).remember(project, project.resolve("a"))

        assertEquals(project.resolve("a"), RememberedImageFolder(store).recall(project))
    }

    @Test
    fun `remembering keeps the other fields of markdownEditing`() {
        store.update(project) { it.putObject("markdownEditing").put("other", "x") }
        RememberedImageFolder(store).remember(project, project.resolve("a"))
        assertEquals("x", checkNotNull(store.read(project)).get("markdownEditing").get("other").stringValue())
    }
}
