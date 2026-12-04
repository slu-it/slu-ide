package dev.sluide.dockersandbox.ask

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class CommitSourceTest {
    @TempDir
    lateinit var root: Path

    private val project get() = root.resolve("proj").createDirectories()

    /** A repository at [path] with a `.git` directory. */
    private fun repo(path: Path): Path = path.createDirectories().also { it.resolve(".git").createDirectories() }

    /** A work tree at [path] whose `.git` file says `gitdir: [target]`. */
    private fun linked(
        path: Path,
        target: String,
    ): Path = path.createDirectories().also { it.resolve(".git").writeText("gitdir: $target\n") }

    @Test
    fun `the project folder itself is the empty path`() {
        assertEquals("", repositoryInProject(repo(project), project))
    }

    @Test
    fun `a repository below the project folder gives its slash-joined path`() {
        assertEquals("libs/x", repositoryInProject(repo(project.resolve("libs/x")), project))
    }

    @Test
    fun `a repository above the project folder is not visible`() {
        val above = repo(root)
        assertNull(repositoryInProject(above, project))
    }

    @Test
    fun `a sibling folder is not visible`() {
        assertNull(repositoryInProject(repo(root.resolve("other")), project))
    }

    @Test
    fun `a repository outside the project folder is not visible even when its gitdir is inside`() {
        project.resolve("gitdir").createDirectories()
        assertNull(repositoryInProject(linked(root.resolve("other"), "../proj/gitdir"), project))
    }

    @Test
    fun `a sibling that shares the project folder's name as a prefix is not visible`() {
        assertNull(repositoryInProject(repo(root.resolve("proj2")), project))
    }

    @Test
    fun `no project folder sees nothing`() {
        assertNull(repositoryInProject(repo(project), null))
    }

    @Test
    fun `a folder without dot git is not visible`() {
        assertNull(repositoryInProject(project.resolve("plain").createDirectories(), project))
    }

    @Test
    fun `a dot git file that is no gitdir line is not visible`() {
        val repository = project.resolve("junk").createDirectories()
        repository.resolve(".git").writeText("nonsense")
        assertNull(repositoryInProject(repository, project))
        // a path that exists inside the project folder is no gitdir without the keyword
        repository.resolve(".git").writeText(".")
        assertNull(repositoryInProject(repository, project))
        repository.resolve(".git").writeText("")
        assertNull(repositoryInProject(repository, project))
    }

    @Test
    fun `a gitdir inside the project folder, relative or absolute, is visible`() {
        project.resolve("modules/.git/modules/m").createDirectories()
        val relative = linked(project.resolve("m1"), "../modules/.git/modules/m")
        val absolute = linked(project.resolve("m2"), project.resolve("modules/.git/modules/m").toString())

        assertEquals("m1", repositoryInProject(relative, project))
        assertEquals("m2", repositoryInProject(absolute, project))
    }

    @Test
    fun `a gitdir outside the project folder is not visible`() {
        root.resolve("elsewhere/gitdir").createDirectories()
        val relative = linked(project.resolve("m1"), "../../elsewhere/gitdir")
        val absolute = linked(project.resolve("m2"), root.resolve("elsewhere/gitdir").toString())

        assertNull(repositoryInProject(relative, project))
        assertNull(repositoryInProject(absolute, project))
    }

    @Test
    fun `a gitdir or common dir that is no valid path is not visible`() {
        assertNull(repositoryInProject(linked(project.resolve("m1"), "a\u0000b"), project))
        val gitdir = project.resolve("wt-git").createDirectories()
        gitdir.resolve("commondir").writeText("a\u0000b\n")
        assertNull(repositoryInProject(linked(project.resolve("m2"), gitdir.toString()), project))
    }

    @Test
    fun `a missing gitdir is not visible`() {
        assertNull(repositoryInProject(linked(project.resolve("m"), "nowhere"), project))
    }

    @Test
    fun `a linked worktree whose common dir is outside the project folder is not visible`() {
        val common = repo(root.resolve("main")).resolve(".git")
        val gitdir = project.resolve("wt-git").createDirectories()
        gitdir.resolve("commondir").writeText("${common}\n")
        assertNull(repositoryInProject(linked(project.resolve("wt"), "../wt-git"), project))
    }

    @Test
    fun `a linked worktree whose relative common dir is outside the project folder is not visible`() {
        repo(root.resolve("main"))
        val gitdir = project.resolve("wt-git").createDirectories()
        gitdir.resolve("commondir").writeText("../../main/.git\n")
        assertNull(repositoryInProject(linked(project.resolve("wt"), "../wt-git"), project))
    }

    @Test
    fun `a linked worktree whose common dir is inside the project folder is visible`() {
        val common = repo(project.resolve("main")).resolve(".git")
        val gitdir = common.resolve("worktrees/wt").createDirectories()
        gitdir.resolve("commondir").writeText("../..\n")
        val other = common.resolve("worktrees/abs").createDirectories()
        other.resolve("commondir").writeText("$common\n")

        assertEquals("wt", repositoryInProject(linked(project.resolve("wt"), gitdir.toString()), project))
        assertEquals("abs", repositoryInProject(linked(project.resolve("abs"), other.toString()), project))
    }

    @Test
    fun `a symlinked project folder is compared by real paths`() {
        repo(project)
        val repository = repo(project.resolve("libs/x"))
        val link = root.resolve("link").createSymbolicLinkPointingTo(project)

        assertEquals("libs/x", repositoryInProject(link.resolve("libs/x"), project))
        assertEquals("libs/x", repositoryInProject(repository, link))
        assertEquals("", repositoryInProject(link, project))
    }

    @Test
    fun `a repository that is a symlink out of the project folder is not visible`() {
        val outside = repo(root.resolve("outside"))
        val link = project.resolve("lnk").createSymbolicLinkPointingTo(outside)
        assertNull(repositoryInProject(link, project))
    }

    @Test
    fun `a repository that does not exist is not visible`() {
        assertNull(repositoryInProject(project.resolve("gone"), project))
        assertNull(repositoryInProject(project, root.resolve("gone")))
    }

    @Test
    fun `a dot git directory that is a symlink out of the project folder is not visible`() {
        val repository = project.resolve("r").createDirectories()
        Files.createSymbolicLink(repository.resolve(".git"), repo(root.resolve("data")).resolve(".git"))
        assertNull(repositoryInProject(repository, project))
    }
}
