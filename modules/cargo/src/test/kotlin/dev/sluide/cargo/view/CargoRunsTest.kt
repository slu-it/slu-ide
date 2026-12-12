package dev.sluide.cargo.view

import dev.sluide.cargo.model.CargoCommands
import dev.sluide.cargo.model.PackageAction
import dev.sluide.cargo.model.TargetKind
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class CargoRunsTest {
    private val single = packageTree(recorded("single.json"), Path.of("/work/Cargo.toml")).single()
    private val members = recorded("ws.json")
    private val user = listOf("--release", "--", "a b")

    private fun target(name: String) = single.targets.first { it.target.name == name }

    @Test
    fun `a double-click or Enter on a target runs it with the arguments last`() {
        val run = defaultRun(target("demo"))

        assertEquals(CargoRun.Target(single.pkg, target("demo").target), run)
        assertEquals(CargoCommands.targetArguments(single.pkg, target("demo").target, user), run?.arguments(user))
        assertEquals(
            listOf("run", "-p", "single", "--example", "demo", "--features", "extra", "--release", "--", "a b"),
            run?.arguments(user),
        )
    }

    @Test
    fun `a double-click or Enter on a package runs nothing, as on a Gradle project`() {
        assertNull(defaultRun(single))
        assertNull(defaultRun(null))
    }

    @Test
    fun `a package action runs the action on the package with the arguments last`() {
        assertEquals(
            listOf("doc", "-p", "single", "--no-deps", "--release", "--", "a b"),
            CargoRun.Action(PackageAction.DOC, single.pkg).arguments(user),
        )
    }

    @ParameterizedTest
    @CsvSource("LIB,Test", "BIN,Run", "EXAMPLE,Run", "TEST,Test", "BENCH,Bench")
    fun `a target's own run is named for what it does`(
        kind: TargetKind,
        label: String,
    ) {
        assertEquals(label, defaultRunLabel(kind))
    }

    @Test
    fun `a package's context menu has the six actions`() {
        val entries = menuEntries(single)

        assertEquals(listOf("Build", "Check", "Test", "Clippy", "Doc", "Clean"), entries.map { it?.label })
        assertEquals(PackageAction.entries.map { CargoRun.Action(it, single.pkg) }, entries.map { it?.run })
    }

    @Test
    fun `a target's context menu has its own run, then its package's actions`() {
        val entries = menuEntries(target("speed"))

        assertEquals(
            listOf("Bench", null, "Build", "Check", "Test", "Clippy", "Doc", "Clean"),
            entries.map { it?.label },
        )
        assertEquals(CargoRun.Target(single.pkg, target("speed").target), entries.first()?.run)
        assertEquals(CargoRun.Action(PackageAction.CLEAN, single.pkg), entries.last()?.run)
        assertEquals(emptyList(), menuEntries(null))
    }

    @Test
    fun `the toolbar acts on the selected package or target's package, else the opened manifest's`() {
        val app = members.packages.first { it.name == "wsapp" }
        val lib = members.packages.first { it.name == "wslib" }
        val libRow = packageTree(members, lib.manifest).first { it.pkg == lib }

        assertEquals(lib, actionPackage(libRow, members, app.manifest))
        assertEquals(lib, actionPackage(libRow.targets.single(), members, app.manifest))
        assertEquals(app, actionPackage(null, members, app.manifest))
        assertNull(actionPackage(null, members, Path.of("/work/Cargo.toml")), "the workspace's own manifest")
        assertNull(actionPackage(null, null, app.manifest), "nothing loaded")
    }

    @Test
    fun `a job names cargo's arguments without the user's, and its process only Cargo`() {
        val job = CargoJob(CargoRun.Target(single.pkg, target("tool").target))

        assertEquals("run -p single --bin tool", job.label)
        assertEquals("Cargo: run -p single --bin tool", job.backgroundName)
        // The arguments the user types can carry secrets (a registry token in `--config`), as GradleJob's.
        assertEquals("Cargo", job.processLabel)
    }
}
