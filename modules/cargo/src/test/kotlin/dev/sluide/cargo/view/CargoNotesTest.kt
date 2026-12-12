package dev.sluide.cargo.view

import dev.sluide.cargo.model.CargoWorkspace
import dev.sluide.cargo.session.CargoLoad
import dev.sluide.projecttrust.ProjectTrustState
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class CargoNotesTest {
    private val trusted = ProjectTrustState.Trusted(emptyList())
    private val loaded = CargoLoad.Loaded(CargoWorkspace(Path.of("/w"), emptyList()), stale = false)

    @Test
    fun `each state but a load shows its note`() {
        assertEquals(
            mapOf(
                CargoLoad.NotLoaded to CargoNote("The packages are not loaded — Refresh to load them."),
                CargoLoad.Loading to CargoNote("Loading…"),
                // A fixed first line that names the next step; cargo's output (or the session's own) below it.
                CargoLoad.Failed("warning: x\nerror: y") to
                    CargoNote("Could not load the packages — Refresh to try again.", details = "warning: x\nerror: y"),
                CargoLoad.NoToolchain to CargoNote("No cargo found.", listOf(NoteLink.INSTALL, NoteLink.RETRY)),
                CargoLoad.Untrusted to CargoNote("Cargo is off until the folder is trusted.", listOf(NoteLink.REVIEW)),
                CargoLoad.OutsideCoverage to CargoNote("This Cargo project is outside what the trust check covers."),
            ),
            listOf(
                CargoLoad.NotLoaded,
                CargoLoad.Loading,
                CargoLoad.Failed("warning: x\nerror: y"),
                CargoLoad.NoToolchain,
                CargoLoad.Untrusted,
                CargoLoad.OutsideCoverage,
            ).associateWith { cargoNote(trusted, it) },
        )
        assertNull(cargoNote(trusted, loaded))
        assertNull(cargoNote(trusted, loaded.copy(stale = true)))
    }

    @Test
    fun `while the trust is checked the note says so, whatever the root shows`() {
        val checking = CargoNote("Checking project trust…")

        assertEquals(checking, cargoNote(ProjectTrustState.Checking, CargoLoad.Untrusted))
        assertEquals(checking, cargoNote(ProjectTrustState.Checking, loaded))
        assertEquals(
            CargoNote("Cargo is off until the folder is trusted.", listOf(NoteLink.REVIEW)),
            cargoNote(ProjectTrustState.Ask(emptyList(), changed = false), CargoLoad.Untrusted),
        )
    }

    @Test
    fun `the view loads a root nobody asked about when it opens`() {
        val rule = LoadRule()

        assertTrue(rule.opened(CargoLoad.NotLoaded))
        for (state in others(CargoLoad.NotLoaded)) assertFalse(rule.opened(state), "$state")
    }

    @Test
    fun `a trust that allows cargo loads what was refused or not asked`() {
        val rule = LoadRule()

        assertTrue(rule.trusted(CargoLoad.Untrusted))
        assertTrue(rule.trusted(CargoLoad.NotLoaded))
        for (state in others(CargoLoad.Untrusted, CargoLoad.NotLoaded, CargoLoad.Loading)) {
            assertFalse(rule.trusted(state), "$state")
        }
    }

    @Test
    fun `a load running when the trust allowed cargo is repeated once if it was refused`() {
        val rule = LoadRule()

        assertFalse(rule.trusted(CargoLoad.Loading))
        assertFalse(rule.changed(CargoLoad.Loading))
        assertTrue(rule.changed(CargoLoad.Untrusted))
        assertFalse(rule.changed(CargoLoad.Untrusted), "once")
    }

    @Test
    fun `a load running when the trust allowed cargo that ends otherwise is not repeated`() {
        val rule = LoadRule()

        assertFalse(rule.trusted(CargoLoad.Loading))
        assertFalse(rule.changed(loaded))
        assertFalse(rule.changed(CargoLoad.Untrusted), "the wait ended with the load")
        assertFalse(LoadRule().changed(CargoLoad.Untrusted), "no trust change waited for it")
        val notRunning = LoadRule()
        notRunning.trusted(CargoLoad.Untrusted)
        assertFalse(notRunning.changed(CargoLoad.Untrusted), "no load ran when the trust changed")
    }

    @Test
    fun `a view opened on a root without cargo loads it again when it goes back to not loaded`() {
        val rule = LoadRule()

        assertFalse(rule.opened(CargoLoad.NoToolchain))
        assertTrue(rule.changed(CargoLoad.NotLoaded))
        assertFalse(rule.changed(CargoLoad.NotLoaded), "once")
    }

    @Test
    fun `a change that tells no cargo and then not loaded loads the root again`() {
        val rule = LoadRule()

        assertFalse(rule.changed(CargoLoad.NoToolchain))
        assertTrue(rule.changed(CargoLoad.NotLoaded))
    }

    @Test
    fun `a root that found no cargo and goes to another state than not loaded is not loaded by the change`() {
        val rule = LoadRule()

        assertFalse(rule.changed(CargoLoad.NoToolchain))
        assertFalse(rule.changed(CargoLoad.Loading))
        assertFalse(rule.changed(CargoLoad.NoToolchain))
        assertFalse(rule.changed(CargoLoad.Untrusted))
    }

    @Test
    fun `a change to not loaded that does not follow no cargo loads nothing`() {
        val rule = LoadRule()

        assertFalse(rule.changed(CargoLoad.Loading))
        assertFalse(rule.changed(CargoLoad.NotLoaded))
        assertFalse(rule.changed(CargoLoad.Untrusted))
        assertFalse(rule.changed(CargoLoad.NotLoaded))
    }

    private fun others(vararg but: CargoLoad): List<CargoLoad> =
        listOf(
            CargoLoad.NotLoaded,
            CargoLoad.Loading,
            loaded,
            loaded.copy(stale = true),
            CargoLoad.Failed("x"),
            CargoLoad.NoToolchain,
            CargoLoad.Untrusted,
            CargoLoad.OutsideCoverage,
        ) - but.toSet()
}
