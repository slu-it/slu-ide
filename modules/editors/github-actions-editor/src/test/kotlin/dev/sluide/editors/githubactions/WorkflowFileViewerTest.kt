package dev.sluide.editors.githubactions

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which files the workflow viewer accepts. */
class WorkflowFileViewerTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `workflows open with their graph only directly in a workflows folder of a github folder`() {
        val viewer = WorkflowFileViewer()
        val workflows = dir.resolve(".github/workflows").createDirectories()
        val names = listOf("ci.yml", "Release.YAML", "notes.txt", "ci.yml.bak")
        assertEquals(
            listOf("ci.yml", "Release.YAML"),
            names.filter { viewer.canOpen(workflows.resolve(it).apply { writeText("on: push\n") }) },
        )
        assertFalse(viewer.canOpen(dir.resolve("ci.yml").apply { writeText("on: push\n") }), "not in .github/workflows")
        assertFalse(viewer.canOpen(workflows.resolve("missing.yml")))
        assertFalse(viewer.canOpen(workflows.resolve("binary.yml").apply { writeBytes(byteArrayOf(0x61, 0)) }))
        assertTrue(viewer.matchesPath(Path.of(".github/workflows/ci.yml")))
        assertFalse(viewer.matchesPath(Path.of(".github/workflows/sub/ci.yml")))
        assertEquals(setOf("yml", "yaml"), viewer.fileExtensions)
    }
}
