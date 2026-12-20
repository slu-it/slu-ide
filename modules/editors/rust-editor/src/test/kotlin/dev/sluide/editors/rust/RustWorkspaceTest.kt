package dev.sluide.editors.rust

import dev.sluide.languageservers.DocumentGate
import dev.sluide.languageservers.EnvironmentProblem
import dev.sluide.languageservers.ProblemAction
import dev.sluide.languageservers.WorkspaceStatus
import dev.sluide.rustcommon.SERVER_STATUS
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** The spec's workspace folders, gate, status line and notice on the spike's layouts (single, ws, mono). */
class RustWorkspaceTest {
    @TempDir
    lateinit var dir: Path

    private val fixture by lazy { RustSpecFixture(dir) }
    private val spec by lazy { fixture.spec }
    private val project by lazy { Files.createDirectories(dir.resolve("work")).toRealPath() }

    private fun layout() {
        // single: a package with a build script at the window folder's level.
        project.resolve("single/Cargo.toml").file("[package]\nname = \"single\"\nversion = \"0.1.0\"\n")
        project.resolve("single/build.rs").file("fn main() {}\n")
        project.resolve("single/src/main.rs").file("fn main() {}\n")
        // ws: a virtual workspace with two members and an excluded package.
        project.resolve("ws/Cargo.toml").file("[workspace]\nmembers = [\"app\", \"lib\"]\nexclude = [\"tools\"]\n")
        project.resolve("ws/app/Cargo.toml").file("[package]\nname = \"app\"\n")
        project.resolve("ws/app/src/main.rs").file("fn main() {}\n")
        project.resolve("ws/lib/Cargo.toml").file("[package]\nname = \"lib\"\n")
        project.resolve("ws/lib/src/deep/mod.rs").file("")
        project.resolve("ws/tools/Cargo.toml").file("[package]\nname = \"tools\"\n")
        project.resolve("ws/tools/src/main.rs").file("fn main() {}\n")
        // mono: two packages in a folder that is no Cargo project, and Rust files outside any package.
        project.resolve("mono/a/Cargo.toml").file("[package]\nname = \"mono-a\"\n")
        project.resolve("mono/a/src/main.rs").file("fn main() {}\n")
        project.resolve("mono/services/b/Cargo.toml").file("[package]\nname = \"mono-b\"\n")
        project.resolve("mono/services/b/src/main.rs").file("fn main() {}\n")
        project.resolve("mono/scripts/loose.rs").file("fn main() {}\n")
        // Not covered by the trust check's walk: a build output and a hidden folder.
        project.resolve("mono/a/target/package/gen/Cargo.toml").file("[package]\nname = \"gen\"\n")
        project.resolve("mono/a/target/package/gen/src/lib.rs").file("")
        project.resolve(".cargo-git/dep/Cargo.toml").file("[package]\nname = \"dep\"\n")
        project.resolve(".cargo-git/dep/src/lib.rs").file("")
    }

    @ParameterizedTest
    @CsvSource(
        "single/src/main.rs, single",
        "single/build.rs, single",
        "ws/app/src/main.rs, ws",
        "ws/lib/src/deep/mod.rs, ws",
        "ws/tools/src/main.rs, ws/tools",
        "mono/a/src/main.rs, mono/a",
        "mono/services/b/src/main.rs, mono/services/b",
    )
    fun `a Rust file's workspace folder is its Cargo workspace or package, and it is served`(
        file: String,
        root: String,
    ) {
        layout()

        assertEquals(project.resolve(root), spec.workspaceFolder(project.resolve(file), project))
        assertEquals(DocumentGate.SERVED, spec.gate(project.resolve(file), project))
    }

    @ParameterizedTest
    @CsvSource(
        "mono/scripts/loose.rs",
        "loose.rs",
        "mono/a/target/package/gen/src/lib.rs",
        ".cargo-git/dep/src/lib.rs",
    )
    fun `a Rust file outside any package the trust check covers has no folder and is not served`(file: String) {
        layout()
        project.resolve("loose.rs").file("")

        assertNull(spec.workspaceFolder(project.resolve(file), project))
        assertEquals(DocumentGate(false), spec.gate(project.resolve(file), project))
    }

    @ParameterizedTest
    @CsvSource(
        "Cargo.toml, true",
        "ws/app/Cargo.toml, true",
        "Cargo.lock, false",
        "cargo.toml, false",
        "src/main.rs, false",
        "Cargo.toml.orig, false",
    )
    fun `only a Cargo toml may move a file's workspace folder`(
        change: String,
        expected: Boolean,
    ) {
        assertEquals(expected, spec.affectsWorkspaceFolders(project.resolve(change)))
    }

    @Test
    fun `the status line names the Cargo package and selects its folder`() {
        layout()

        assertEquals(
            WorkspaceStatus("Cargo single", project.resolve("single"), project.resolve("single").toString()),
            spec.workspaceStatus(project.resolve("single"), project),
        )
        assertEquals("Cargo mono-b", spec.workspaceStatus(project.resolve("mono/services/b"), project)?.text)
    }

    @Test
    fun `a virtual workspace and a manifest without a package name show the folder's name`() {
        layout()
        project
            .resolve(
                "other/Cargo.toml",
            ).file("[workspace]\nname = \"not a package\"\n[dependencies]\nname = \"x\"\n")

        assertEquals("Cargo ws", spec.workspaceStatus(project.resolve("ws"), project)?.text)
        assertEquals("Cargo other", spec.workspaceStatus(project.resolve("other"), project)?.text)
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "[package]\\nname = 'single-quoted'|single-quoted",
            "  [ package ]  # the package\\n  name   =   \"spaced\"  # its name|spaced",
            "[workspace]\\nmembers = []\\n\\n[package]\\nversion = \"1\"\\nname = \"after\"|after",
            "[package.metadata]\\nname = \"meta\"|folder",
            "[[bin]]\\nname = \"tool\"|folder",
            "[package]\\nversion = \"1\"\\n[[bin]]\\nname = \"tool\"|folder",
            "[package]\\nname = \"\"|folder",
            "[package]\\nname = \"bell\\u0007\\u001b[31mred\"|bell[31mred",
        ],
    )
    fun `the package name is read from the package table only`(
        manifest: String,
        expected: String,
    ) {
        val folder = project.resolve("folder")
        folder.resolve("Cargo.toml").file(unescape(manifest))

        assertEquals("Cargo $expected", spec.workspaceStatus(folder, project)?.text)
    }

    @Test
    fun `a huge manifest is read only at its start, and a folder in its place shows the folder's name`() {
        val huge = project.resolve("huge")
        huge.resolve("Cargo.toml").file("# " + "x".repeat(100_000) + "\n[package]\nname = \"late\"\n")
        val folderManifest = project.resolve("odd")
        Files.createDirectories(folderManifest.resolve("Cargo.toml"))

        assertEquals("Cargo huge", spec.workspaceStatus(huge, project)?.text)
        assertEquals("Cargo odd", spec.workspaceStatus(folderManifest, project)?.text)
    }

    @Test
    fun `an unreadable manifest shows the folder's name`() {
        val locked = project.resolve("locked")
        val manifest = locked.resolve("Cargo.toml").file("[package]\nname = \"secret\"\n")
        Files.setPosixFilePermissions(manifest, emptySet())
        assumeFalse(Files.isReadable(manifest), "the manifest stays readable (root, or no POSIX permissions)")
        assertEquals("Cargo locked", spec.workspaceStatus(locked, project)?.text)
    }

    @Test
    fun `a pipe in the manifest's place is not opened`() {
        // Opening a named pipe for reading blocks until a writer comes: the FX thread would hang.
        val folder = Files.createDirectories(project.resolve("piped"))
        val pipe = folder.resolve("Cargo.toml")
        val made = runCatching { ProcessBuilder("mkfifo", pipe.toString()).start().waitFor() == 0 }.getOrDefault(false)
        assumeTrue(made, "no mkfifo here")

        val name = CompletableFuture.supplyAsync { cargoName(folder) }
        try {
            assertEquals("piped", name.get(10, TimeUnit.SECONDS))
        } catch (e: TimeoutException) {
            Files.newOutputStream(pipe).close() // The writer that lets the blocked reader go.
            fail("the pipe was opened")
        }
    }

    @Test
    fun `no status line for a file without a workspace folder`() {
        assertNull(spec.workspaceStatus(null, project))
    }

    @Test
    fun `while the server loads the line says only so, and a warning or error once loaded adds a mark`() {
        layout()
        val root = project.resolve("single")
        val session = spec.sessionExtension(project, RecordingAccess())
        session.onFolderAdded(root)

        // roots-only-status.jsonl L18: the folder's load still carries the empty start's error until its fetch ends.
        session.onNotification(SERVER_STATUS, status("error", false, "Failed to load workspaces."))
        assertEquals(
            WorkspaceStatus("Cargo single · loading…", root, root.toString()),
            spec.workspaceStatus(root, project),
        )

        // L35, L238.
        session.onNotification(SERVER_STATUS, status("ok", false, null))
        assertEquals("Cargo single · loading…", spec.workspaceStatus(root, project)?.text)
        session.onNotification(SERVER_STATUS, status("ok", true, null))
        assertEquals(WorkspaceStatus("Cargo single", root, root.toString()), spec.workspaceStatus(root, project))

        // old-toolchain.jsonl's message, as a status (the warning a client with serverStatus gets instead).
        session.onNotification(SERVER_STATUS, status("warning", true, "outdated toolchain"))
        assertEquals(
            WorkspaceStatus("Cargo single · ⚠", root, "$root\noutdated toolchain"),
            spec.workspaceStatus(root, project),
        )
        // The status is the server's: every Cargo folder's line shows it.
        assertEquals("Cargo mono-a · ⚠", spec.workspaceStatus(project.resolve("mono/a"), project)?.text)
    }

    @Test
    fun `the server's message shows its links as their text, and a long one is cut`() {
        layout()
        val root = project.resolve("single")
        val session = spec.sessionExtension(project, RecordingAccess())
        session.onFolderAdded(root)

        // roots-only-status.jsonl L4's link, then a link without backticks and a bracket that is no link.
        val linked =
            "Consider adding the `Cargo.toml` of the workspace to the " +
                "[`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting. " +
                "See [the book](https://rust-analyzer.github.io/book/) and [this]."
        session.onNotification(SERVER_STATUS, status("warning", true, linked))
        assertEquals(
            "$root\nConsider adding the `Cargo.toml` of the workspace to the linkedProjects setting. " +
                "See the book and [this].",
            spec.workspaceStatus(root, project)?.tooltip,
        )

        session.onNotification(SERVER_STATUS, status("error", true, "e".repeat(501)))
        assertEquals("$root\n" + "e".repeat(500) + "…", spec.workspaceStatus(root, project)?.tooltip)
        session.onNotification(SERVER_STATUS, status("error", true, "e".repeat(500)))
        assertEquals("$root\n" + "e".repeat(500), spec.workspaceStatus(root, project)?.tooltip)
        // A warning without a message has the mark and only the folder in the tooltip.
        session.onNotification(SERVER_STATUS, status("warning", true, null))
        assertEquals(WorkspaceStatus("Cargo single · ⚠", root, root.toString()), spec.workspaceStatus(root, project))
    }

    @Test
    fun `no notice before the first start has looked for cargo, nor once it found one`() {
        layout()
        val file = project.resolve("single/src/main.rs")
        assertNull(spec.environmentProblem(file, project))

        fixture.useCustomAnalyzer()
        spec.command(project)

        assertNull(spec.environmentProblem(file, project))
    }

    @Test
    fun `without cargo a Rust file of a package gets the notice to install Rust or to look again`() {
        layout()
        fixture.useCustomAnalyzer()
        fixture.toolchain = null
        spec.command(project)

        val problem = checkNotNull(spec.environmentProblem(project.resolve("ws/app/src/main.rs"), project))

        assertEquals(project, problem.folder)
        assertEquals("Rust toolchain not found", problem.message)
        assertTrue(problem.dismissible)
        assertEquals(
            ProblemAction.Terminal(
                "Install Rust…",
                "Install Rust",
                "curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh",
            ),
            problem.actions[0],
        )
        assertEquals("Retry", problem.actions[1].label)
        assertEquals(2, problem.actions.size)
    }

    @Test
    fun `Retry forgets the cargo lookup and restarts the server`() {
        layout()
        fixture.useCustomAnalyzer()
        fixture.toolchain = null
        spec.command(project)
        val access = RecordingAccess()
        spec.sessionExtension(project, access)
        val retry = assertIs<ProblemAction.Callback>(notice().actions[1])

        retry.perform()

        assertEquals(1, fixture.forgets.size)
        fixture.dispatch.runAll()
        assertEquals(1, access.restarts.size)
    }

    @Test
    fun `Retry without a session only forgets the lookup`() {
        layout()
        fixture.useCustomAnalyzer()
        fixture.toolchain = null
        spec.command(project)

        assertIs<ProblemAction.Callback>(notice().actions[1]).perform()

        assertEquals(1, fixture.forgets.size)
    }

    @Test
    fun `a start that finds cargo again ends the notice`() {
        layout()
        fixture.useCustomAnalyzer()
        val found = fixture.toolchain
        fixture.toolchain = null
        spec.command(project)
        fixture.toolchain = found

        spec.command(project)

        assertNull(spec.environmentProblem(project.resolve("single/src/main.rs"), project))
        assertFalse(fixture.lookups.isEmpty())
    }

    private fun notice(): EnvironmentProblem =
        checkNotNull(spec.environmentProblem(project.resolve("single/src/main.rs"), project))

    private fun unescape(text: String) =
        text
            .replace("\\n", "\n")
            .replace("\\u0007", "\u0007")
            .replace("\\u001b", "\u001b")
}
