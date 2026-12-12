package dev.sluide.cargo.view

import dev.sluide.cargo.model.CargoMetadata
import dev.sluide.cargo.model.CargoPackage
import dev.sluide.cargo.model.CargoTarget
import dev.sluide.cargo.model.CargoWorkspace
import dev.sluide.cargo.model.TargetKind
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

/** The tree of the recorded workspaces (`/work` is their root). */
internal class PackageTreeTest {
    @Test
    fun `a package row shows its name and version, its targets their kind and the features they need`() {
        val tree = packageTree(recorded("single.json"), Path.of("/work/Cargo.toml"))

        assertEquals("single 0.3.1", tree.single().label)
        assertEquals(
            listOf(
                "lib single null",
                "bin single null",
                "bin tool null",
                "example demo (features: extra)",
                "test integration null",
                "bench speed null",
            ),
            tree.single().targets.map { "${it.kind} ${it.target.name} ${it.features}" },
        )
        assertEquals(
            setOf(tree.single().pkg),
            tree
                .single()
                .targets
                .map { it.pkg }
                .toSet(),
        )
    }

    @Test
    fun `several features are listed with commas`() {
        val target = CargoTarget("demo", TargetKind.EXAMPLE, Path.of("/w/examples/demo.rs"), listOf("extra", "fast"))
        val pkg = CargoPackage("p", "1.0.0", Path.of("/w/Cargo.toml"), listOf(target))

        val row = packageTree(CargoWorkspace(Path.of("/w"), listOf(pkg)), pkg.manifest).single().targets.single()

        assertEquals("(features: extra, fast)", row.features)
    }

    @ParameterizedTest
    @CsvSource("LIB,lib", "BIN,bin", "EXAMPLE,example", "TEST,test", "BENCH,bench")
    fun `each kind has its label`(
        kind: TargetKind,
        label: String,
    ) {
        assertEquals(label, kindLabel(kind))
    }

    @Test
    fun `the packages keep the workspace's order`() {
        val tree = packageTree(recorded("rg.json"), Path.of("/work/Cargo.toml"))

        assertEquals(recorded("rg.json").packages, tree.map { it.pkg })
        assertEquals("ripgrep 16.0.0", tree.last().label)
    }

    @Test
    fun `the one package is expanded wherever the opened manifest is`() {
        val tree = packageTree(recorded("single.json"), Path.of("/elsewhere/Cargo.toml"))

        assertEquals(listOf(true), tree.map { it.expanded })
    }

    @Test
    fun `of several packages only the opened manifest's is expanded`() {
        val member = packageTree(recorded("rg.json"), Path.of("/work/crates/cli/Cargo.toml"))
        val root = packageTree(recorded("rg.json"), Path.of("/work/Cargo.toml"))
        val virtual = packageTree(recorded("ws.json"), Path.of("/work/Cargo.toml"))

        assertEquals(listOf("grep-cli"), member.filter { it.expanded }.map { it.pkg.name })
        assertEquals(listOf("ripgrep"), root.filter { it.expanded }.map { it.pkg.name })
        assertEquals(listOf(false, false), virtual.map { it.expanded })
    }
}

/** A recorded `cargo metadata` output of the model's test resources, parsed by the real parser. */
internal fun recorded(name: String): CargoWorkspace =
    CargoMetadata.parse(
        checkNotNull(PackageTreeTest::class.java.getResourceAsStream("/dev/sluide/cargo/model/$name"))
            .use { it.readBytes().toString(Charsets.UTF_8) },
    )
