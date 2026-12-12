package dev.sluide.editors.rust

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import dev.sluide.languageservers.FakeLanguageServers
import dev.sluide.languageservers.LspUris
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The spec in a real session against rust-analyzer replayed from roots-only-status.jsonl (the project `plain`, folders
 * mode, the status declared): the folder reaches the server before the file, the status line follows the load, and a
 * changed check command reaches the server, which pulls the new settings.
 */
class RustAnalyzerSessionTest {
    @TempDir
    lateinit var dir: Path

    private val fixture by lazy { RustSpecFixture(dir).apply { useCustomAnalyzer() } }
    private val spec by lazy { fixture.spec }
    private val project by lazy { Files.createDirectories(dir.resolve("plain")).toRealPath() }
    private val main by lazy { project.resolve("src/main.rs") }
    private val gson = Gson()
    private val text = "fn main() {\n    let s: String = String::from(\"hi\");\n    println!(\"{}\", s.len());\n}\n"

    private fun withServer(body: (FakeLanguageServers, ReplayedRustAnalyzer) -> Unit) {
        project.resolve("Cargo.toml").file("[package]\nname = \"plain\"\nversion = \"0.1.0\"\nedition = \"2021\"\n")
        main.file(text)
        var replayed: ReplayedRustAnalyzer? = null
        FakeLanguageServers(listOf(spec), project, newServer = {
            ReplayedRustAnalyzer("roots-only-status", project).also { replayed = it }
        }).use { fake ->
            fake.servers
                .session(spec)
                .documents
                .open(main, "rust", text)
            fake.awaitRunning(spec)
            body(fake, checkNotNull(replayed))
        }
    }

    @Test
    fun `the Cargo folder reaches rust-analyzer before its file, and the status line follows the load`() {
        withServer { fake, server ->
            awaitCondition("the load to end") { spec.session?.status == RustStatus(RustHealth.OK, true, null) }

            val params = checkNotNull(server.initializeParams)
            assertNull(params.rootUri)
            assertEquals(emptyList(), params.workspaceFolders.orEmpty())
            assertEquals(
                gson.toJsonTree(rustAnalyzerOptions(RustCheckCommand.CHECK)),
                params.initializationOptions,
            )
            assertEquals(
                JsonObject().apply { addProperty("serverStatusNotification", true) },
                params.capabilities.experimental,
            )
            val sent = server.calls.filter { it.startsWith("didChangeWorkspaceFolders") || it.startsWith("didOpen") }
            assertEquals(listOf("didChangeWorkspaceFolders +${LspUris.of(project)}", "didOpen $text"), sent)
            assertEquals(
                project,
                fake.servers
                    .session(spec)
                    .workspaceFolderOf(main)
                    .value,
            )
            assertEquals("Cargo plain", spec.workspaceStatus(project, project)?.text)
        }
    }

    @Test
    fun `a changed check command is sent to rust-analyzer, which pulls the new settings`() {
        withServer { _, server ->
            awaitCondition("the load to end") { spec.session?.status?.quiescent == true }

            fixture.fakes.settings.applyCheckCommand(RustCheckCommand.CLIPPY)
            fixture.dispatch.runAll()

            val clippy = gson.toJsonTree(rustAnalyzerOptions(RustCheckCommand.CLIPPY))
            awaitCondition("the configuration change") { server.configurationChanges.isNotEmpty() }
            assertEquals(clippy, server.configurationChanges.single().settings)
            // roots-only-status.jsonl L250: rust-analyzer asks for its section and uses the answer.
            awaitCondition("the pulled settings") { server.configurationAnswers.isNotEmpty() }
            assertEquals(JsonArray().apply { add(clippy) }, gson.toJsonTree(server.configurationAnswers.single()))
            assertTrue(server.calls.none { it == "shutdown" }, "nothing restarted")
        }
    }
}
