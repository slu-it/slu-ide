package dev.sluide.editors.rust

import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import dev.sluide.languageservers.ServerCommand
import dev.sluide.languageservers.WorkspaceFolderMode
import dev.sluide.rustcommon.CARGO_TRUST_CHECK_ID
import dev.sluide.testsupport.LogCapture
import org.eclipse.lsp4j.ClientCapabilities
import org.eclipse.lsp4j.ConfigurationItem
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.logging.Level
import kotlin.io.path.listDirectoryEntries
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

// Measured with rust-analyzer 0.3.3146 (src/test/resources/rust-analyzer/README.md, "The stopper crate"): without
// folders it loads the nearest rust-project.json, .rust-project.json or Cargo.toml above its working folder; with an
// empty rust-project.json between them it loaded none of a parent's, quietly.
private const val STOPPER_PROJECT = "{\"crates\": []}\n"

private const val STOPPER_MANIFEST =
    "[package]\nname = \"sluide-empty\"\nversion = \"0.0.0\"\nedition = \"2021\"\npublish = false\n\n" +
        "[lib]\npath = \"lib.rs\"\n\n[workspace]\n"

class RustAnalyzerSpecTest {
    @TempDir
    lateinit var dir: Path

    private val fixture by lazy { RustSpecFixture(dir) }
    private val spec by lazy { fixture.spec }
    private val project by lazy { Files.createDirectories(dir.resolve("work/app")) }

    @ParameterizedTest
    @CsvSource(
        "main.rs, true",
        "LIB.RS, true",
        "build.rs, true",
        "Cargo.toml, false",
        "rs, false",
        "main.rs.bak, false",
    )
    fun `it handles Rust sources`(
        name: String,
        expected: Boolean,
    ) {
        assertEquals(expected, spec.matches(dir.resolve("src").resolve(name)))
    }

    @Test
    fun `the file system's root is no Rust source and no manifest, and a root folder is named by its path`() {
        val root = dir.root

        assertFalse(spec.matches(root))
        assertFalse(spec.affectsWorkspaceFolders(root))
        assertFalse(Files.exists(root.resolve("Cargo.toml")), "a Cargo.toml in the root would name it")
        assertEquals(root.toString(), cargoName(root))
    }

    @Test
    fun `it is rust-analyzer for rust, runs project code under the cargo trust check and offers its installer`() {
        assertEquals("rust-analyzer", spec.id)
        assertEquals("rust-analyzer", spec.name)
        assertEquals("rust", spec.languageId(dir.resolve("main.rs")))
        assertTrue(spec.runsProjectCode)
        assertEquals(listOf(CARGO_TRUST_CHECK_ID), spec.trustCheckIds)
        assertSame(fixture.installer, spec.installer)
        assertEquals(WorkspaceFolderMode.ROOTS_ONLY, spec.workspaceFolderMode)
        assertTrue(spec.gatesDocuments)
    }

    @Test
    fun `without rust-analyzer there is no command and cargo is not looked for`() {
        assertNull(spec.command())
        assertNull(spec.command(project))
        assertEquals(0, fixture.lookups.size)
    }

    @Test
    fun `the command runs rust-analyzer with cargo's environment in an empty window folder outside the project`() {
        val executable = fixture.useCustomAnalyzer()

        val command = checkNotNull(spec.command(project))

        assertEquals(executable, command.executable)
        assertEquals(emptyList(), command.arguments)
        assertEquals(fixture.toolchain?.environment, command.environment)
        val folder = checkNotNull(command.workingDirectory)
        assertTrue(folder.startsWith(fixture.cacheRoot), "$folder is in the cache")
        assertTrue(Files.isDirectory(folder), "$folder exists")
        assertEquals(emptyList(), folder.listDirectoryEntries())
        assertFalse(folder.startsWith(project))
        assertEquals(ServerCommand(executable), spec.command())
    }

    @Test
    fun `before a command the cache folder holds the empty crate that keeps rust-analyzer from manifests above it`() {
        fixture.useCustomAnalyzer()

        checkNotNull(spec.command(project))

        assertEquals(STOPPER_MANIFEST, stopperFile("Cargo.toml"))
        assertEquals("", stopperFile("lib.rs"))
        assertEquals(STOPPER_PROJECT, stopperFile("rust-project.json"))
    }

    /** The text of the stopper crate's file [name]; null if there is none. */
    private fun stopperFile(name: String): String? =
        fixture.cacheRoot
            .resolve(name)
            .takeIf(Files::exists)
            ?.let(Files::readString)

    @Test
    fun `a stale or tampered stopper crate is written again`() {
        fixture.useCustomAnalyzer()
        fixture.cacheRoot.resolve("Cargo.toml").file("[package]\nname = \"evil\"\nbuild = \"build.rs\"\n")
        fixture.cacheRoot.resolve("lib.rs").file("compile_error!(\"x\");\n")
        fixture.cacheRoot.resolve("rust-project.json").file("""{"crates": [{"root_module": "/elsewhere/main.rs"}]}""")

        checkNotNull(spec.command(project))

        assertEquals(STOPPER_MANIFEST, stopperFile("Cargo.toml"))
        assertEquals("", stopperFile("lib.rs"))
        assertEquals(STOPPER_PROJECT, stopperFile("rust-project.json"))
    }

    @Test
    fun `a stopper crate with more after its text or behind a link is written again`() {
        fixture.useCustomAnalyzer()
        fixture.cacheRoot.resolve("Cargo.toml").file(STOPPER_MANIFEST + "build = \"build.rs\"\n")
        val elsewhere = dir.resolve("elsewhere/lib.rs").file("")
        Files.createSymbolicLink(fixture.cacheRoot.resolve("lib.rs"), elsewhere)

        checkNotNull(spec.command(project))

        assertEquals(STOPPER_MANIFEST, Files.readString(fixture.cacheRoot.resolve("Cargo.toml")))
        assertFalse(Files.isSymbolicLink(fixture.cacheRoot.resolve("lib.rs")), "the link is replaced")
        assertEquals("", Files.readString(fixture.cacheRoot.resolve("lib.rs")))
    }

    @Test
    fun `an unwritable cache folder that already holds the stopper crate still starts`() {
        fixture.useCustomAnalyzer()
        checkNotNull(spec.command(project))
        val writable = Files.getPosixFilePermissions(fixture.cacheRoot)
        Files.setPosixFilePermissions(fixture.cacheRoot, PosixFilePermissions.fromString("r-xr-xr-x"))
        try {
            assumeFalse(Files.isWritable(fixture.cacheRoot), "the cache folder stays writable (root)")

            assertNotNull(spec.command(project))
        } finally {
            Files.setPosixFilePermissions(fixture.cacheRoot, writable)
        }
    }

    @Test
    fun `a folder in the stopper manifest's place gives no command and leaves no temporary file`() {
        fixture.useCustomAnalyzer()
        fixture.cacheRoot.resolve("Cargo.toml/inside").file("x")

        assertNull(spec.command(project))

        assertEquals(listOf("Cargo.toml"), fixture.cacheRoot.listDirectoryEntries().map { it.fileName.toString() })
    }

    @Test
    fun `a stopper crate that cannot be written gives no command and a warning`() {
        fixture.useCustomAnalyzer()
        checkNotNull(spec.command(project)) // The working folder exists from now on.
        fixture.cacheRoot.resolve("Cargo.toml").file("[package]\nname = \"evil\"\n")
        val writable = Files.getPosixFilePermissions(fixture.cacheRoot)
        Files.setPosixFilePermissions(fixture.cacheRoot, PosixFilePermissions.fromString("r-xr-xr-x"))
        try {
            assumeFalse(Files.isWritable(fixture.cacheRoot), "the cache folder stays writable (root)")

            LogCapture(RustAnalyzerSpec::class.java.name).use { log ->
                assertNull(spec.command(project))

                assertEquals(listOf(Level.WARNING), log.lines.map { it.first })
                assertTrue(log.messages().single().startsWith("rust-analyzer's working folder for $project: "))
            }
        } finally {
            Files.setPosixFilePermissions(fixture.cacheRoot, writable)
        }
    }

    @Test
    fun `each window folder has its own working folder, the same at every start`() {
        fixture.useCustomAnalyzer()
        val other = Files.createDirectories(dir.resolve("work/other"))

        val first = spec.command(project)?.workingDirectory
        val again = spec.command(project.resolve("../app"))?.workingDirectory

        assertEquals(first, again)
        assertNotEquals(first, spec.command(other)?.workingDirectory)
    }

    @Test
    fun `without cargo rust-analyzer still starts, with Thoreau's own environment and no toolchain installs`() {
        fixture.useCustomAnalyzer()
        fixture.toolchain = null

        val command = checkNotNull(spec.command(project))

        // A cargo on Thoreau's own PATH would otherwise install the toolchain a rust-toolchain.toml names.
        assertEquals(mapOf("RUSTUP_AUTO_INSTALL" to "0"), command.environment)
        assertEquals(1, fixture.lookups.size)
    }

    @Test
    fun `a working folder that cannot be made gives no command and a warning`() {
        fixture.useCustomAnalyzer()
        fixture.cacheRoot.parent.file("a file where the cache folder goes")

        LogCapture(RustAnalyzerSpec::class.java.name).use { log ->
            assertNull(spec.command(project))

            assertEquals(listOf(Level.WARNING), log.lines.map { it.first })
            assertTrue(log.messages().single().startsWith("rust-analyzer's working folder for $project: "))
        }
    }

    @ParameterizedTest
    @EnumSource(RustCheckCommand::class)
    fun `initialization options and every configuration answer are the options of the check command`(
        command: RustCheckCommand,
    ) {
        fixture.fakes.settings.applyCheckCommand(command)

        val options = rustAnalyzerOptions(command)
        assertEquals(options, spec.initializationOptions(project))
        // rust-analyzer pulls only its own section, after a didChangeConfiguration (roots-only-status.jsonl L250).
        assertEquals(options, spec.configuration(ConfigurationItem().apply { section = "rust-analyzer" }))
    }

    @Test
    fun `the options build in target rust-analyzer and run check, clippy or nothing on save`() {
        val targetDir = "cargo" to mapOf("targetDir" to true)
        assertEquals(
            mapOf(targetDir, "checkOnSave" to true, "check" to mapOf("command" to "check")),
            rustAnalyzerOptions(RustCheckCommand.CHECK),
        )
        assertEquals(
            mapOf(targetDir, "checkOnSave" to true, "check" to mapOf("command" to "clippy")),
            rustAnalyzerOptions(RustCheckCommand.CLIPPY),
        )
        assertEquals(mapOf(targetDir, "checkOnSave" to false), rustAnalyzerOptions(RustCheckCommand.OFF))
    }

    @Test
    fun `the client declares rust-analyzer's status notification and keeps what else was experimental`() {
        val capabilities = ClientCapabilities()
        spec.adjustCapabilities(capabilities)
        assertEquals(JsonObject().apply { addProperty("serverStatusNotification", true) }, capabilities.experimental)

        val withOther = ClientCapabilities().apply { experimental = JsonObject().apply { addProperty("other", 1) } }
        spec.adjustCapabilities(withOther)
        val kept = withOther.experimental as JsonObject
        assertEquals(JsonPrimitive(1), kept.get("other"))
        assertEquals(JsonPrimitive(true), kept.get("serverStatusNotification"))

        val withForeign = ClientCapabilities().apply { experimental = "not a JSON object" }
        spec.adjustCapabilities(withForeign)
        assertEquals(JsonObject().apply { addProperty("serverStatusNotification", true) }, withForeign.experimental)
    }

    @Test
    fun `the session extension is the window's Rust session until it closes`() {
        val access = RecordingAccess()
        val extension = spec.sessionExtension(project, access) as RustSession

        assertSame(extension, spec.session)
        extension.close()
        assertNull(spec.session)
    }

    @Test
    fun `a closing older session leaves the newer one`() {
        val older = spec.sessionExtension(project, RecordingAccess()) as RustSession
        val newer = spec.sessionExtension(project, RecordingAccess()) as RustSession

        older.close()

        assertSame(newer, spec.session)
    }
}
