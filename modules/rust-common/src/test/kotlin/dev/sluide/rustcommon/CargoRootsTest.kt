package dev.sluide.rustcommon

import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CargoRootsTest {
    @TempDir
    lateinit var project: Path

    private fun write(
        relative: String,
        text: String = "",
    ): Path {
        val file = project.resolve(relative)
        file.parent.createDirectories()
        file.writeText(text)
        return file
    }

    private fun pkg(folder: String) =
        write(if (folder.isEmpty()) "Cargo.toml" else "$folder/Cargo.toml", "[package]\nname = \"x\"\n")

    @Test
    fun `a single package is its own package and workspace root`() {
        pkg("single")
        val file = write("single/src/main.rs")

        assertEquals(project.resolve("single"), CargoRoots.packageRoot(file, project))
        assertEquals(project.resolve("single"), CargoRoots.workspaceRoot(project.resolve("single"), project))
    }

    @Test
    fun `the package root is the nearest Cargo toml from the file's folder up to the project folder, inclusive`() {
        pkg("")
        pkg("a")
        val deep = write("a/src/bin/deep/main.rs")
        val atTop = write("top.rs")

        assertEquals(project.resolve("a"), CargoRoots.packageRoot(deep, project))
        assertEquals(project, CargoRoots.packageRoot(atTop, project))
        assertEquals(project.resolve("a"), CargoRoots.packageRoot(project.resolve("a/Cargo.toml"), project))
    }

    @Test
    fun `no package root without a Cargo toml or for a directory called Cargo toml`() {
        val plain = write("plain/src/main.rs")
        project.resolve("dir/Cargo.toml").createDirectories()
        val inDir = write("dir/x.rs")

        assertNull(CargoRoots.packageRoot(plain, project))
        assertNull(CargoRoots.packageRoot(inDir, project))
    }

    @Test
    fun `a file outside the project folder has no package root even if a Cargo toml is above it`() {
        val outside = Files.createTempDirectory("rust-common-outside")
        try {
            outside.resolve("Cargo.toml").writeText("[package]\n")
            val file =
                outside
                    .resolve("src")
                    .createDirectories()
                    .resolve("lib.rs")
                    .also { it.writeText("") }

            assertNull(CargoRoots.packageRoot(file, project))
            assertNull(CargoRoots.packageRoot(project, project))
        } finally {
            outside.toFile().deleteRecursively()
        }
    }

    @Test
    fun `paths are normalized before they are compared`() {
        pkg("a")
        val file = write("a/src/lib.rs")

        assertEquals(
            project.resolve("a"),
            CargoRoots.packageRoot(project.resolve("a/src/../src/lib.rs"), project.resolve("./")),
        )
        assertEquals(file.parent.parent, CargoRoots.packageRoot(file, project.resolve("a/src/..")))
    }

    @Test
    fun `members of a workspace have the workspace root above them`() {
        write("ws/Cargo.toml", "[workspace]\nmembers = [\"lib\", \"app\"]\n")
        pkg("ws/lib")
        pkg("ws/app")

        assertEquals(project.resolve("ws"), CargoRoots.workspaceRoot(project.resolve("ws/lib"), project))
        assertEquals(project.resolve("ws"), CargoRoots.workspaceRoot(project.resolve("ws/app"), project))
        assertEquals(project.resolve("ws"), CargoRoots.workspaceRoot(project.resolve("ws"), project))
    }

    @Test
    fun `a monorepo folder without a Cargo toml has one root per package`() {
        pkg("mono/a")
        pkg("mono/services/b")

        assertEquals(project.resolve("mono/a"), CargoRoots.workspaceRoot(project.resolve("mono/a"), project))
        assertEquals(
            project.resolve("mono/services/b"),
            CargoRoots.workspaceRoot(project.resolve("mono/services/b"), project),
        )
    }

    @Test
    fun `the workspace root is not looked for above the project folder`() {
        write("ws/Cargo.toml", "[workspace]\n")
        pkg("ws/app")

        assertEquals(
            project.resolve("ws/app"),
            CargoRoots.workspaceRoot(project.resolve("ws/app"), project.resolve("ws/app")),
        )
    }

    @Test
    fun `a workspace excluding a package by a multi-line array does not contain it`() {
        write(
            "ws/Cargo.toml",
            """
            [workspace]
            members = ["app"]
            exclude = [
                "other", # a comment with "quotes" and ] inside
                "tools/gen",
            ]
            """.trimIndent(),
        )
        pkg("ws/app")
        pkg("ws/tools/gen")
        pkg("ws/tools/gen/inner")
        pkg("ws/tools/generic")
        pkg("ws/other")

        assertEquals(project.resolve("ws"), CargoRoots.workspaceRoot(project.resolve("ws/app"), project))
        assertEquals(
            project.resolve("ws/tools/gen"),
            CargoRoots.workspaceRoot(project.resolve("ws/tools/gen"), project),
        )
        assertEquals(
            project.resolve("ws/tools/gen/inner"),
            CargoRoots.workspaceRoot(project.resolve("ws/tools/gen/inner"), project),
        )
        assertEquals(project.resolve("ws"), CargoRoots.workspaceRoot(project.resolve("ws/tools/generic"), project))
        assertEquals(project.resolve("ws/other"), CargoRoots.workspaceRoot(project.resolve("ws/other"), project))
    }

    @Test
    fun `exclude entries may be single-quoted, start with dot slash, end with a slash or hold a hash`() {
        write("ws/Cargo.toml", "[workspace]\nexclude = ['a/', \"./b\", 'c#d', \"e#f\"] # and \"g\"\n")
        for (name in listOf("a", "b", "c#d", "e#f", "g")) pkg("ws/$name")

        for (name in listOf("a", "b", "c#d", "e#f")) {
            assertEquals(
                project.resolve("ws/$name"),
                CargoRoots.workspaceRoot(project.resolve("ws/$name"), project),
                name,
            )
        }
        assertEquals(project.resolve("ws"), CargoRoots.workspaceRoot(project.resolve("ws/g"), project))
    }

    @Test
    fun `an exclude in another table does not count`() {
        write("ws/Cargo.toml", "[workspace]\nmembers = []\n\n[package.metadata]\nexclude = [\"app\"]\n")
        pkg("ws/app")

        assertEquals(project.resolve("ws"), CargoRoots.workspaceRoot(project.resolve("ws/app"), project))
    }

    @Test
    fun `a workspace header may be spaced and have a trailing comment`() {
        write("ws/Cargo.toml", "  [ workspace ]   # members are found by path\n")
        pkg("ws/app")

        assertEquals(project.resolve("ws"), CargoRoots.workspaceRoot(project.resolve("ws/app"), project))
    }

    @Test
    fun `only an exact workspace header counts, not a workspace table with a suffix or a key`() {
        // Cargo requires [workspace] for [workspace.dependencies] to be valid, so a file with only the latter is not
        // a workspace root; a key or a comment mentioning it is not one either.
        write("dep/Cargo.toml", "[workspace.dependencies]\nserde = \"1\"\n")
        write("key/Cargo.toml", "workspace = \"[workspace]\"\n[package]\n")
        write("comment/Cargo.toml", "# [workspace]\n[package]\n")
        write("members/Cargo.toml", "[package]\nname = \"x\"\n[workspace.package]\n")
        pkg("dep/app")
        pkg("key/app")
        pkg("comment/app")
        pkg("members/app")

        for (folder in listOf("dep", "key", "comment", "members")) {
            assertEquals(
                project.resolve("$folder/app"),
                CargoRoots.workspaceRoot(project.resolve("$folder/app"), project),
                folder,
            )
        }
    }

    @Test
    fun `an unreadable Cargo toml counts as no workspace, and a huge one is read only in part`() {
        project.resolve("ws/Cargo.toml").createDirectories()
        pkg("ws/app")
        write("big/Cargo.toml", "# ".repeat(600_000) + "\n[workspace]\n")
        pkg("big/app")

        assertEquals(project.resolve("ws/app"), CargoRoots.workspaceRoot(project.resolve("ws/app"), project))
        assertEquals(project.resolve("big/app"), CargoRoots.workspaceRoot(project.resolve("big/app"), project))
    }

    @Test
    fun `the nearest workspace wins and a workspace in the middle of the way up is found`() {
        write("outer/Cargo.toml", "[workspace]\n")
        write("outer/inner/Cargo.toml", "[workspace]\n")
        pkg("outer/inner/app")

        assertEquals(
            project.resolve("outer/inner"),
            CargoRoots.workspaceRoot(project.resolve("outer/inner/app"), project),
        )
    }

    @Test
    fun `a named pipe called Cargo toml is not opened and counts as no workspace`() {
        val fifo = project.resolve("ws/Cargo.toml")
        fifo.parent.createDirectories()
        val made = runCatching { ProcessBuilder("mkfifo", fifo.toString()).start().waitFor() }.getOrNull()
        assumeTrue(made == 0, "no mkfifo")
        pkg("ws/app")

        // Opening a pipe blocks for good, interrupt or not; the bounded wait turns that into a failure.
        val root =
            assertTimeoutPreemptively<Path>(Duration.ofSeconds(20)) {
                CargoRoots.workspaceRoot(project.resolve("ws/app"), project)
            }

        assertEquals(project.resolve("ws/app"), root)
    }

    @Test
    fun `a manifest is read once however many packages ask for the workspace root`() {
        write("ws/Cargo.toml", "[workspace]\nexclude = [\"x\"]\n")
        for (name in listOf("a", "b", "c")) pkg("ws/$name")
        pkg("ws/x")
        val reads = mutableListOf<Path>()
        val manifests =
            CargoManifests { toml ->
                reads.add(toml)
                CargoRoots.readManifest(toml)
            }

        val roots =
            listOf("a", "b", "c", "x").map { CargoRoots.workspaceRoot(project.resolve("ws/$it"), project, manifests) }

        assertEquals(List(3) { project.resolve("ws") } + listOf(project.resolve("ws/x")), roots)
        assertEquals(1, reads.count { it == project.resolve("ws/Cargo.toml") })
        assertEquals(1, reads.count { it == project.resolve("ws/a/Cargo.toml") })
        // x is excluded, so its own manifest and the project folder's (a missing file, also remembered) are read.
        assertEquals(1, reads.count { it == project.resolve("Cargo.toml") })
    }
}
