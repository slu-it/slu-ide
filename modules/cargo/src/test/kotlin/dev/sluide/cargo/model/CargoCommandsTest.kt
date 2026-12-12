package dev.sluide.cargo.model

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class CargoCommandsTest {
    private fun fixture(name: String) =
        CargoCommandsTest::class.java
            .getResourceAsStream("/dev/sluide/cargo/model/$name")!!
            .use { it.readBytes().toString(Charsets.UTF_8) }

    private val pkg = CargoPackage("app", "1.0.0", Path.of("/work/app/Cargo.toml"), emptyList())

    private fun target(
        kind: TargetKind,
        name: String = "tool",
    ) = CargoTarget(name, kind, Path.of("/work/app/src/x.rs"), emptyList())

    @Test
    fun `each package action is its cargo command with -p`() {
        val expected =
            mapOf(
                PackageAction.BUILD to listOf("build", "-p", "app"),
                PackageAction.CHECK to listOf("check", "-p", "app"),
                PackageAction.TEST to listOf("test", "-p", "app"),
                PackageAction.CLIPPY to listOf("clippy", "-p", "app"),
                PackageAction.DOC to listOf("doc", "-p", "app", "--no-deps"),
                PackageAction.CLEAN to listOf("clean", "-p", "app"),
            )

        assertEquals(PackageAction.entries.toSet(), expected.keys)
        expected.forEach { (action, arguments) ->
            assertEquals(arguments, CargoCommands.packageArguments(action, pkg, emptyList()), action.name)
        }
    }

    @Test
    fun `the user's arguments come last and unchanged`() {
        val typed = listOf("--release", "--features", "a b", "--", "x y")

        assertEquals(
            listOf("doc", "-p", "app", "--no-deps") + typed,
            CargoCommands.packageArguments(PackageAction.DOC, pkg, typed),
        )
        assertEquals(
            listOf("run", "-p", "app", "--bin", "tool") + typed,
            CargoCommands.targetArguments(pkg, target(TargetKind.BIN), typed),
        )
    }

    @Test
    fun `a target's double-click command depends on its kind`() {
        val expected =
            mapOf(
                TargetKind.BIN to listOf("run", "-p", "app", "--bin", "tool"),
                TargetKind.EXAMPLE to listOf("run", "-p", "app", "--example", "tool"),
                TargetKind.TEST to listOf("test", "-p", "app", "--test", "tool"),
                TargetKind.BENCH to listOf("bench", "-p", "app", "--bench", "tool"),
                TargetKind.LIB to listOf("test", "-p", "app", "--lib"),
            )

        assertEquals(TargetKind.entries.toSet(), expected.keys)
        expected.forEach { (kind, arguments) ->
            assertEquals(arguments, CargoCommands.targetArguments(pkg, target(kind), emptyList()), kind.name)
        }
    }

    @Test
    fun `a target that needs features says so, between its command and the user's arguments`() {
        val demo = CargoTarget("demo", TargetKind.EXAMPLE, Path.of("/work/examples/demo.rs"), listOf("extra", "more"))
        val test = target(TargetKind.TEST).copy(requiredFeatures = listOf("net"))
        val bench = target(TargetKind.BENCH).copy(requiredFeatures = listOf("net"))

        assertEquals(
            listOf("run", "-p", "app", "--example", "demo", "--features", "extra,more", "--release"),
            CargoCommands.targetArguments(pkg, demo, listOf("--release")),
        )
        assertEquals(
            listOf("test", "-p", "app", "--test", "tool", "--features", "net"),
            CargoCommands.targetArguments(pkg, test, emptyList()),
        )
        assertEquals(
            listOf("bench", "-p", "app", "--bench", "tool", "--features", "net"),
            CargoCommands.targetArguments(pkg, bench, emptyList()),
        )
    }

    @Test
    fun `the recorded example that needs a feature runs with it`() {
        val single = CargoMetadata.parse(fixture("single.json")).packages.single()
        val demo = single.targets.single { it.name == "demo" }

        assertEquals(
            listOf("run", "-p", "single", "--example", "demo", "--features", "extra"),
            CargoCommands.targetArguments(single, demo, emptyList()),
        )
    }

    @Test
    fun `the command line is cargo and the quoted arguments`() {
        assertEquals(
            "cargo build -p app --release",
            CargoCommands.commandLine(null, listOf("build", "-p", "app", "--release")),
        )
        assertEquals("cargo", CargoCommands.commandLine(null, emptyList()))
        assertEquals("cargo", CargoCommands.commandLine("  ", emptyList()))
    }

    @Test
    fun `words with spaces, quotes and shell characters are quoted`() {
        assertEquals(
            "cargo run -p 'my app' --bin 'it'\\''s' --features 'a b' -- '\$HOME' ';rm -rf x'",
            CargoCommands.commandLine(
                null,
                listOf("run", "-p", "my app", "--bin", "it's", "--features", "a b", "--", "\$HOME", ";rm -rf x"),
            ),
        )
    }

    @Test
    fun `a custom cargo path replaces cargo and is quoted`() {
        assertEquals("/opt/cargo/bin/cargo build", CargoCommands.commandLine("/opt/cargo/bin/cargo", listOf("build")))
        assertEquals(
            "'/Users/me/My Tools/it'\\''s/cargo' build",
            CargoCommands.commandLine("/Users/me/My Tools/it's/cargo", listOf("build")),
        )
    }
}
