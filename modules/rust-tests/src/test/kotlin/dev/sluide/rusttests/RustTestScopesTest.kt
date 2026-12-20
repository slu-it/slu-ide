package dev.sluide.rusttests

import dev.sluide.cargo.model.CargoPackage
import dev.sluide.cargo.model.CargoTarget
import dev.sluide.cargo.model.CargoWorkspace
import dev.sluide.cargo.model.TargetKind
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class RustTestScopesTest {
    @ParameterizedTest(name = "{0} -> {1} {2}")
    @MethodSource("mappings")
    fun `a file or folder maps to its cargo selection and module filter`(
        path: String,
        selection: List<String>,
        filter: String?,
    ) {
        val directory = !path.endsWith(".rs") && !path.endsWith(".md")

        assertEquals(TestScope(selection, filter), RustTestScopes.scopeFor(workspace, Path.of(path), directory))
    }

    @ParameterizedTest(name = "{0} runs nothing")
    @MethodSource("nothing")
    fun `a path with no tests runs nothing`(path: String) {
        val directory = !path.endsWith(".rs") && !path.endsWith(".md")

        assertNull(RustTestScopes.scopeFor(workspace, Path.of(path), directory))
    }

    @Test
    fun `each conventional folder runs the targets of its own kind`() {
        fun scope(path: String) = RustTestScopes.scopeFor(workspace, Path.of(path), true)

        assertEquals(TestScope(listOf("-p", "demo", "--lib", "--bins")), scope("/w/demo/src"))
        assertEquals(TestScope(listOf("-p", "demo", "--bins")), scope("/w/demo/src/bin"))
        assertEquals(TestScope(listOf("-p", "demo", "--test", "*")), scope("/w/demo/tests"))
        assertEquals(TestScope(listOf("-p", "demo", "--examples")), scope("/w/demo/examples"))
        assertEquals(TestScope(listOf("-p", "demo", "--benches")), scope("/w/demo/benches"))
        assertNull(scope("/w/other/src/bin"))
        assertNull(scope("/w/other/tests"))
        assertNull(scope("/w/other/examples"))
        assertNull(scope("/w/other/benches"))
    }

    @Test
    fun `a file is never taken for the workspace, a package or a folder of packages`() {
        for (path in listOf("/w", "/w/demo", "/w/crates")) {
            assertNull(RustTestScopes.scopeFor(workspace, Path.of(path), false), path)
        }
    }

    @Test
    fun `the workspace root of a single package is the whole workspace`() {
        val single = workspace("/s", pkg("/s", "single", lib("/s/src/lib.rs")))

        assertEquals(TestScope(listOf("--workspace")), RustTestScopes.scopeFor(single, Path.of("/s"), true))
    }

    @Test
    fun `a path with dots is normalized before it is compared`() {
        assertEquals(
            TestScope(listOf("-p", "demo", "--lib"), "a::"),
            RustTestScopes.scopeFor(workspace, Path.of("/w/demo/src/x/../a.rs"), false),
        )
    }

    @Test
    fun `a file below a root package of a workspace belongs to the root package`() {
        val rooted =
            workspace(
                "/r",
                pkg("/r", "rooted", lib("/r/src/lib.rs")),
                pkg("/r/member", "member", lib("/r/member/src/lib.rs")),
            )

        assertEquals(
            TestScope(listOf("-p", "rooted", "--lib"), "a::"),
            RustTestScopes.scopeFor(rooted, Path.of("/r/src/a.rs"), false),
        )
        assertEquals(
            TestScope(listOf("-p", "member", "--lib"), "a::"),
            RustTestScopes.scopeFor(rooted, Path.of("/r/member/src/a.rs"), false),
        )
        assertEquals(
            TestScope(listOf("-p", "member")),
            RustTestScopes.scopeFor(rooted, Path.of("/r/member"), true),
        )
    }

    @Test
    fun `a folder with members below it and inside the root package runs its members`() {
        val rooted =
            workspace(
                "/r",
                pkg("/r", "rooted", lib("/r/src/lib.rs")),
                pkg("/r/crates/a", "a", lib("/r/crates/a/src/lib.rs")),
                pkg("/r/crates/b", "b", lib("/r/crates/b/src/lib.rs")),
            )

        assertEquals(
            TestScope(listOf("-p", "a", "-p", "b")),
            RustTestScopes.scopeFor(rooted, Path.of("/r/crates"), true),
        )
    }

    private companion object {
        private fun lib(source: String) = CargoTarget("lib", TargetKind.LIB, Path.of(source), emptyList())

        private fun target(
            kind: TargetKind,
            name: String,
            source: String,
            features: List<String> = emptyList(),
        ) = CargoTarget(name, kind, Path.of(source), features)

        private fun pkg(
            root: String,
            name: String,
            vararg targets: CargoTarget,
        ) = CargoPackage(name, "0.1.0", Path.of(root, "Cargo.toml"), targets.toList())

        private fun workspace(
            root: String,
            vararg packages: CargoPackage,
        ) = CargoWorkspace(Path.of(root), packages.sortedBy { it.name })

        val workspace =
            workspace(
                "/w",
                pkg(
                    "/w/demo",
                    "demo",
                    lib("/w/demo/src/lib.rs"),
                    target(TargetKind.BIN, "demo", "/w/demo/src/main.rs"),
                    target(TargetKind.BIN, "tool", "/w/demo/src/bin/tool.rs"),
                    target(TargetKind.TEST, "api", "/w/demo/tests/api.rs"),
                    target(TargetKind.TEST, "sub", "/w/demo/tests/sub/main.rs"),
                    target(TargetKind.EXAMPLE, "ex", "/w/demo/examples/ex.rs"),
                    target(TargetKind.BENCH, "bb", "/w/demo/benches/bb.rs"),
                ),
                pkg("/w/demo/inner", "inner", lib("/w/demo/inner/src/lib.rs")),
                pkg("/w/other", "other", lib("/w/other/src/lib.rs")),
                pkg("/w/crates/binonly", "binonly", target(TargetKind.BIN, "binonly", "/w/crates/binonly/src/main.rs")),
                pkg("/w/crates/libonly", "libonly", lib("/w/crates/libonly/src/lib.rs")),
                pkg(
                    "/w/feat",
                    "feat",
                    target(TargetKind.BIN, "needs", "/w/feat/src/bin/needs.rs", listOf("f1", "f2")),
                ),
                pkg(
                    "/w/multi",
                    "multi",
                    lib("/w/multi/src/lib.rs"),
                    target(TargetKind.BIN, "multi", "/w/multi/src/bin/multi/main.rs"),
                ),
                pkg("/w/odd", "odd", lib("/w/odd/lib.rs")),
                // Listed binary first: the library still wins a shared folder.
                pkg(
                    "/w/rev",
                    "rev",
                    target(TargetKind.BIN, "rev", "/w/rev/src/main.rs"),
                    lib("/w/rev/src/lib.rs"),
                ),
                pkg(
                    "/w/cli",
                    "cli",
                    lib("/w/cli/src/lib.rs"),
                    target(TargetKind.BIN, "cli", "/w/cli/src/cli/main.rs"),
                ),
            )

        @JvmStatic
        fun mappings(): List<Arguments> =
            listOf(
                // The workspace, a package, a folder of packages.
                row("/w", listOf("--workspace")),
                row("/w/demo", listOf("-p", "demo")),
                row("/w/crates", listOf("-p", "binonly", "-p", "libonly")),
                // A target's root file, one run per kind.
                row("/w/demo/src/lib.rs", listOf("-p", "demo", "--lib")),
                row("/w/demo/src/main.rs", listOf("-p", "demo", "--bin", "demo")),
                row("/w/demo/src/bin/tool.rs", listOf("-p", "demo", "--bin", "tool")),
                row("/w/demo/tests/api.rs", listOf("-p", "demo", "--test", "api")),
                row("/w/demo/tests/sub/main.rs", listOf("-p", "demo", "--test", "sub")),
                row("/w/demo/examples/ex.rs", listOf("-p", "demo", "--example", "ex")),
                row("/w/demo/benches/bb.rs", listOf("-p", "demo", "--bench", "bb")),
                row("/w/feat/src/bin/needs.rs", listOf("-p", "feat", "--bin", "needs", "--features", "f1,f2")),
                // Folders of a package.
                row("/w/demo/src", listOf("-p", "demo", "--lib", "--bins")),
                row("/w/crates/binonly/src", listOf("-p", "binonly", "--bins")),
                row("/w/crates/libonly/src", listOf("-p", "libonly", "--lib")),
                row("/w/demo/src/bin", listOf("-p", "demo", "--bins")),
                row("/w/demo/tests", listOf("-p", "demo", "--test", "*")),
                row("/w/demo/tests/sub", listOf("-p", "demo", "--test", "sub")),
                row("/w/demo/examples", listOf("-p", "demo", "--examples")),
                row("/w/demo/benches", listOf("-p", "demo", "--benches")),
                row("/w/multi/src/bin/multi", listOf("-p", "multi", "--bin", "multi")),
                // Modules below a target's root folder.
                row("/w/demo/src/a.rs", listOf("-p", "demo", "--lib"), "a::"),
                row("/w/demo/src/a/b.rs", listOf("-p", "demo", "--lib"), "a::b::"),
                row("/w/demo/src/a/b/mod.rs", listOf("-p", "demo", "--lib"), "a::b::"),
                row("/w/demo/src/a/b", listOf("-p", "demo", "--lib"), "a::b::"),
                row("/w/demo/src/a", listOf("-p", "demo", "--lib"), "a::"),
                row("/w/crates/binonly/src/m.rs", listOf("-p", "binonly", "--bin", "binonly"), "m::"),
                row("/w/multi/src/bin/multi/util.rs", listOf("-p", "multi", "--bin", "multi"), "util::"),
                row("/w/demo/tests/sub/helper.rs", listOf("-p", "demo", "--test", "sub"), "helper::"),
                row("/w/demo/tests/sub/helper/mod.rs", listOf("-p", "demo", "--test", "sub"), "helper::"),
                row("/w/demo/inner/src/a.rs", listOf("-p", "inner", "--lib"), "a::"),
                row("/w/rev/src/a.rs", listOf("-p", "rev", "--lib"), "a::"),
                row("/w/cli/src/cli/util.rs", listOf("-p", "cli", "--bin", "cli"), "util::"),
                row("/w/cli/src/other.rs", listOf("-p", "cli", "--lib"), "other::"),
                row("/w/demo/src/a/mod", listOf("-p", "demo", "--lib"), "a::mod::"),
            )

        @JvmStatic
        fun nothing(): List<String> =
            listOf(
                // Outside the workspace and outside every package.
                "/elsewhere/src/lib.rs",
                "/w/docs",
                "/w/docs/x.rs",
                // In a package, but no target holds it.
                "/w/demo/target",
                "/w/demo/target/debug/x.rs",
                "/w/demo/README.md",
                "/w/demo/build.rs",
                "/w/demo/src/mod.rs",
                "/w/demo/src/notes.md",
                "/w/other/tests",
                "/w/other/examples",
                "/w/other/benches",
                "/w/other/src/bin",
                // The files of a flat folder own no modules: tests/common/mod.rs is not a module of tests/api.rs.
                "/w/demo/tests/common/mod.rs",
                "/w/demo/tests/helper.rs",
                "/w/demo/examples/util.rs",
                "/w/demo/src/bin/y.rs",
                // A library at the package root would claim everything below the package.
                "/w/odd/other/mod.rs",
                "/w/odd/tests/x.rs",
            )

        private fun row(
            path: String,
            selection: List<String>,
            filter: String? = null,
        ) = Arguments.of(path, selection, filter)
    }
}
