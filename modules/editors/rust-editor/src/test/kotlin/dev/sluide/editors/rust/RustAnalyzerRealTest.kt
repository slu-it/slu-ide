package dev.sluide.editors.rust

import dev.sluide.filewatcher.FileWatcher
import dev.sluide.languageservers.LanguageServers
import dev.sluide.languageservers.LspUris
import dev.sluide.rustcommon.CargoSettings
import dev.sluide.rustcommon.CargoToolchains
import org.eclipse.lsp4j.HoverParams
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/**
 * The spec's real command on a real rust-analyzer (`SLUIDE_TEST_RUST_ANALYZER` names its executable; skipped without
 * it or without a cargo [CargoToolchains] finds) through the real [LanguageServers], on a Cargo project without
 * dependencies: the server loads it in folders mode until its status is quiescent and healthy, and a hover over a
 * function of the standard library names it. Builds into the project's `target/rust-analyzer` only.
 */
class RustAnalyzerRealTest {
    @TempDir
    lateinit var dir: Path

    private val fx = Executors.newSingleThreadExecutor()

    @AfterTest
    fun stopFx() {
        fx.shutdownNow()
    }

    private fun <T> onFx(action: () -> T): T = fx.submit<T> { action() }.get(60, TimeUnit.SECONDS)

    @Test
    fun `rust-analyzer loads a Cargo project and hovers over a function of the standard library`() {
        val analyzer = System.getenv("SLUIDE_TEST_RUST_ANALYZER")
        assumeTrue(analyzer != null, "SLUIDE_TEST_RUST_ANALYZER names no rust-analyzer")
        val fakes = RustFakes(dir)
        val cargoSettings = CargoSettings(fakes.store)
        val toolchains = CargoToolchains(cargoSettings)
        assumeTrue(toolchains.find() != null, "no cargo found")
        fakes.settings.apply(checkNotNull(analyzer))
        val project = Files.createDirectories(dir.resolve("hello")).toRealPath()
        project.resolve("Cargo.toml").file("[package]\nname = \"hello\"\nversion = \"0.1.0\"\nedition = \"2021\"\n")
        val text = "fn main() {\n    let s = String::from(\"hi\");\n    println!(\"{}\", s.len());\n}\n"
        val main = project.resolve("src/main.rs").file(text)
        val spec =
            RustAnalyzerSpec(
                fakes.installer(),
                fakes.settings,
                toolchains::find,
                toolchains::forget,
                toolchains::onForget,
                dir.resolve("cache"),
                fx::execute,
            )
        val servers =
            LanguageServers(
                listOf(spec),
                { project },
                { _, _ -> true },
                FileWatcher(fx::execute, 200.milliseconds),
                fx::execute,
            )
        try {
            val started = System.nanoTime()
            onFx { servers.session(spec).documents.open(main, "rust", text) }
            awaitCondition("the load to end", 300) {
                onFx { spec.session?.status } == RustStatus(RustHealth.OK, true, null)
            }
            println(
                "rust-analyzer real run: loaded after ${TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started)} s",
            )
            assertEquals("Cargo hello", onFx { spec.workspaceStatus(project, project)?.text })

            val hover = hover(servers, spec, main, Position(1, 21))

            assertTrue("pub fn from(s: &str) -> String" in hover || "fn from(s: &str) -> String" in hover, hover)
            // The check runs once the load ended (roots-only-status.jsonl L238, L240), into its own folder.
            awaitCondition("the check to build in target/rust-analyzer", 120) {
                Files.isDirectory(project.resolve("target/rust-analyzer"))
            }
        } finally {
            onFx { servers.close() }
        }
    }

    /** The hover's markdown at [position] of [file]; asked again while it is empty (no signal says "indexed"). */
    private fun hover(
        servers: LanguageServers,
        spec: RustAnalyzerSpec,
        file: Path,
        position: Position,
    ): String {
        val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(1)
        while (true) {
            val result = CompletableFuture<String?>()
            val params = HoverParams(TextDocumentIdentifier(LspUris.of(file)), position)
            onFx {
                servers.session(spec).request(
                    { it.textDocumentService.hover(params) },
                    { result.complete(it?.contents?.right?.value) },
                    { result.completeExceptionally(it) },
                )
            }
            result.get(60, TimeUnit.SECONDS)?.let { return it }
            check(System.nanoTime() < deadline) { "no hover at $position of $file" }
            Thread.sleep(500) // The server has no signal for "indexed"; asked again.
        }
    }
}
