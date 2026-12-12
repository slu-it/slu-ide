package dev.sluide.cargo.view

import dev.sluide.cargo.model.PackageAction
import dev.sluide.cargo.session.CargoLoad
import dev.sluide.editors.core.SplitMode
import dev.sluide.projecttrust.ProjectTrustState
import dev.sluide.projecttrust.TrustFinding
import dev.sluide.rustcommon.RUSTUP_INSTALL_COMMAND
import javafx.scene.control.ScrollPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.io.IOException
import java.io.UncheckedIOException
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Loading the Cargo view's packages: the tree, the notes of the states and their links, the trust, shared loads and
 * stale marks. The texts and rules are CargoNotesTest's and PackageTreeTest's. Needs a display.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class CargoFileViewLoadingUiTest : CargoFileViewUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    private fun rows(view: CargoFileView) =
        view.packages.tree.root.children
            .map { (it.value as TreePackage).label to it.isExpanded }

    @Test
    fun `the root is looked up off the FX thread, Loading shows until it is known, an outdated lookup does nothing`(
        robot: FxRobot,
    ) {
        workspace()
        val lookups = LinkedBlockingQueue<Runnable>()
        views.lookups = Executor { lookups += it }
        val windowHost = host
        robot.interact {
            (CargoFileViewer().open(folder.resolve("app/Cargo.toml")) as CargoFileView).let {
                it.host = windowHost
                it.dispose()
            }
        }
        WaitForAsyncUtils.waitForFxEvents()
        assertEquals(0, lookups.size, "a view closed at once looks nothing up")

        val closed = open(robot)
        eventually(robot) { assertEquals(1, lookups.size) }
        robot.interact { closed.dispose() }
        lookups.remove().run()
        WaitForAsyncUtils.waitForFxEvents()
        assertEquals(CargoLoad.NotLoaded, session.state(project), "a closed view loads nothing")

        val view = open(robot)
        eventually(robot) {
            assertEquals(1, lookups.size)
            assertEquals(CargoNote("Loading…"), view.packages.shownNote)
        }
        lookups.remove().run()
        awaitPackages(robot, view)
        robot.interact { assertEquals(listOf("wsapp 0.1.0" to true, "wslib 0.1.0" to false), rows(view)) }

        // Moved twice before the first lookup ended: only the last one counts.
        robot.interact {
            assertTrue(view.moved(folder.resolve("lib/Cargo.toml")))
            assertTrue(view.moved(folder.resolve("app/Cargo.toml")))
        }
        val (lib, app) = lookups.remove() to lookups.remove()
        app.run()
        awaitPackages(robot, view)
        lib.run()
        WaitForAsyncUtils.waitForFxEvents()
        robot.interact { assertEquals(listOf("wsapp 0.1.0" to true, "wslib 0.1.0" to false), rows(view)) }
        assertEquals(1, loadCount())
        // Without a selection the toolbar acts on the opened manifest's package: still app's.
        robot.interact {
            view.packages.tree.selectionModel
                .clearSelection()
            view.actions.getValue(PackageAction.BUILD).fire()
        }
        eventually(
            robot,
        ) { assertEquals("build|-p|wsapp|", runLines().lastOrNull()?.substringBeforeLast("|")?.plus("|")) }
    }

    @Test
    fun `a root lookup that fails ends with the note of a root outside the trust check, not Loading for good`(
        robot: FxRobot,
    ) {
        workspace()
        views.findRoot = { _, _ -> throw UncheckedIOException(IOException("unreadable")) }

        val view = open(robot)

        eventually(robot) {
            assertEquals(
                CargoNote("This Cargo project is outside what the trust check covers."),
                view.packages.shownNote,
            )
        }
        assertEquals(0, loadCount())
    }

    @Test
    fun `it opens in Split with the workspace's packages, views of a root share one load, a save marks them stale`(
        robot: FxRobot,
    ) {
        workspace()
        val app = open(robot)
        robot.interact {
            assertEquals(SplitMode.SPLIT, app.split.mode.get())
            assertTrue(app.split.modeButtons.all { it.isVisible })
        }
        awaitPackages(robot, app)
        robot.interact {
            assertEquals(listOf("wsapp 0.1.0" to true, "wslib 0.1.0" to false), rows(app))
            assertEquals("wsapp", cell(robot, app, "wsapp").let { (it.item as TreeTarget).target.name })
        }

        val lib = open(robot, "lib/Cargo.toml")
        awaitPackages(robot, lib)
        robot.interact { assertEquals(listOf("wsapp 0.1.0" to false, "wslib 0.1.0" to true), rows(lib)) }
        assertEquals(1, loadCount(), "the second view shows the first one's load")

        lateinit var selected: Any
        robot.interact {
            app.packages.tree.selectionModel
                .select(1)
            selected = app.packages.tree.selectionModel.selectedItem
        }
        robot.interact { session.fileSaved(project.resolve("lib/Cargo.toml")) }
        eventually(robot) {
            assertTrue(app.packages.stale.isVisible, "app stale")
            assertTrue(lib.packages.stale.isVisible, "lib stale")
        }
        robot.interact { assertSame(selected, app.packages.tree.selectionModel.selectedItem, "the same rows") }

        // Checked again, the trust's note takes the place of the tree and its mark.
        val checked = CountDownLatch(1)
        checkGate = checked
        robot.interact { trust.open(folder) }
        eventually(robot) {
            assertEquals(CargoNote("Checking project trust…"), app.packages.shownNote)
            assertFalse(app.packages.stale.isVisible, "no mark over a note")
        }
        checked.countDown()
        eventually(robot) { assertTrue(app.packages.stale.isVisible, "the mark is back with the tree") }
        robot.interact { lib.refresh.fire() }
        eventually(robot) {
            assertFalse(app.packages.stale.isVisible, "app reloaded")
            assertFalse(lib.packages.stale.isVisible, "lib reloaded")
        }
        assertEquals(2, loadCount())
    }

    @Test
    fun `while the trust is checked the tree says so, untrusted it offers Review, trusting loads`(robot: FxRobot) {
        workspace()
        val checked = CountDownLatch(1)
        findings = listOf(TrustFinding("Cargo builds in ."))
        checkGate = checked
        val view = open(robot)
        eventually(robot) { assertEquals(CargoNote("Checking project trust…"), view.packages.shownNote) }

        checked.countDown()
        eventually(robot) {
            assertIs<ProjectTrustState.Ask>(trust.state.get())
            assertEquals(
                CargoNote("Cargo is off until the folder is trusted.", listOf(NoteLink.REVIEW)),
                view.packages.shownNote,
            )
        }
        robot.interact { link(view, "Review…").fire() }
        assertEquals(1, reviews)
        assertEquals(0, loadCount(), "nothing ran")

        robot.interact { trust.decide(assertIs<ProjectTrustState.Ask>(trust.state.get()), true, remember = false) }
        awaitPackages(robot, view)
        assertEquals(1, loadCount())
    }

    @Test
    fun `deciding not to trust the folder loads nothing`(robot: FxRobot) {
        workspace()
        findings = listOf(TrustFinding("Cargo builds in ."))
        val view = open(robot)
        eventually(robot) {
            assertEquals(
                CargoNote("Cargo is off until the folder is trusted.", listOf(NoteLink.REVIEW)),
                view.packages.shownNote,
            )
        }
        val asked = allowsCalls.get()

        robot.interact { trust.decide(assertIs<ProjectTrustState.Ask>(trust.state.get()), false, remember = false) }
        eventually(robot) {
            assertIs<ProjectTrustState.Untrusted>(trust.state.get())
            assertEquals(CargoLoad.Untrusted, session.state(project))
        }
        // Loads run one at a time: once Refresh's ended, a load the decision asked for would have too.
        robot.interact { view.refresh.fire() }
        eventually(robot) { assertEquals(CargoLoad.Untrusted, session.state(project)) }

        assertEquals(asked + 1, allowsCalls.get(), "only Refresh's load asked the trust")
        assertEquals(0, loadCount())
    }

    @Test
    fun `while the root is looked up, Refresh does nothing, the note follows the trust, the session's changes wait`(
        robot: FxRobot,
    ) {
        workspace()
        val checked = CountDownLatch(1)
        checkGate = checked
        val lookups = LinkedBlockingQueue<Runnable>()
        views.lookups = Executor { lookups += it }
        val view = open(robot)
        eventually(robot) {
            assertEquals(1, lookups.size)
            assertEquals(CargoNote("Checking project trust…"), view.packages.shownNote)
        }

        robot.interact { view.refresh.fire() }
        checked.countDown()
        eventually(robot) { assertEquals(CargoNote("Loading…"), view.packages.shownNote) }
        robot.interact {
            session.load(project)
            assertEquals(CargoNote("Loading…"), view.packages.shownNote)
        }

        lookups.remove().run()
        awaitPackages(robot, view)
        assertEquals(1, loadCount())
    }

    @Test
    fun `a change of the session that comes after the view closed changes nothing`(robot: FxRobot) {
        workspace()
        val view = open(robot)
        awaitPackages(robot, view)
        val asked = CountDownLatch(1)
        allowsGate = asked
        val loaded = CountDownLatch(1)
        // After the view's listener: once it ran, the view's change waits on the FX thread.
        session.onChange { if (session.state(project) is CargoLoad.Loaded) loaded.countDown() }
        robot.interact { view.refresh.fire() }

        robot.interact {
            asked.countDown()
            assertTrue(loaded.await(20, TimeUnit.SECONDS))
            view.dispose()
        }
        WaitForAsyncUtils.waitForFxEvents()

        robot.interact { assertEquals(CargoNote("Loading…"), view.packages.shownNote) }
    }

    @Test
    fun `a load that ran while the folder became trusted and was refused loads once more`(robot: FxRobot) {
        workspace()
        findings = listOf(TrustFinding("Cargo builds in ."))
        val asked = CountDownLatch(1)
        allowsGate = asked
        val view = open(robot)
        eventually(robot) {
            assertIs<ProjectTrustState.Ask>(trust.state.get())
            assertEquals(CargoLoad.Loading, session.state(project))
        }

        robot.interact { trust.decide(assertIs<ProjectTrustState.Ask>(trust.state.get()), true, remember = false) }
        asked.countDown()

        awaitPackages(robot, view)
        assertEquals(1, loadCount())
    }

    @Test
    fun `closed, the controller of a view lets go of the window's trust and session`(robot: FxRobot) {
        workspace()
        lateinit var released: WeakReference<CargoPackages>
        robot.interact { released = closedPackages() }

        // Poll with a deadline: one System.gc() is only a request.
        val deadline = System.nanoTime() + 5_000_000_000
        while (released.get() != null && System.nanoTime() < deadline) {
            System.gc()
            Thread.sleep(10)
        }
        assertNull(released.get())
    }

    /** A controller on the window's parts, closed; in a function of its own, so no local slot of the test keeps it. */
    private fun closedPackages(): WeakReference<CargoPackages> {
        val packages = CargoPackages(views, PackageTreePane(), { project.resolve("app/Cargo.toml") }, { project })
        packages.close()
        return WeakReference(packages)
    }

    @Test
    fun `a failed reload shows cargo's error in place of the tree, with nothing selected and the actions off`(
        robot: FxRobot,
    ) {
        workspace()
        val view = open(robot)
        awaitPackages(robot, view)
        robot.interact {
            val tree = view.packages.tree
            tree.selectionModel.select(
                tree.root.children
                    .first()
                    .children
                    .first(),
            )
            assertFalse(view.actions.values.any { it.isDisable }, "a target's package is chosen")
        }

        brokenManifest.writeText("error: broken manifest\n")
        robot.interact {
            view.refresh.fire()
            assertEquals(CargoNote("Loading…"), view.packages.shownNote, "at once")
        }

        eventually(robot) {
            assertEquals(
                CargoNote("Could not load the packages — Refresh to try again.", details = "error: broken manifest"),
                view.packages.shownNote,
            )
            assertNull(view.packages.selectedRow)
            assertTrue(view.actions.values.all { it.isDisable })
        }
    }

    @Test
    fun `cargo's long output shows below the note in full, in a box that scrolls`(robot: FxRobot) {
        workspace()
        val output =
            (1..20).joinToString(
                "\n",
            ) { "warning: unused manifest key: package.metadata.key$it in app/Cargo.toml" }
        brokenManifest.writeText(output)

        val view = open(robot)

        val details = view.packages.details
        eventually(robot) {
            assertEquals("Could not load the packages — Refresh to try again.", view.packages.shownNote?.text)
            assertTrue(details.isVisible, "the details show")
            assertEquals(output, details.text)
            assertEquals("Monospaced", details.font.family, "cargo's carets point at columns")
        }
        robot.interact {
            val scroll = details.lookup(".scroll-pane") as ScrollPane
            assertTrue(
                scroll.content.layoutBounds.height > scroll.viewportBounds.height,
                "the box is lower than its 20 lines: they scroll",
            )
            assertTrue(details.height < view.packages.node.height, "the box fits the pane")
            details.selectAll()
            assertEquals(output, details.selectedText)
        }
    }

    @Test
    fun `without cargo the note offers Install Rust and Retry, which reach the window and the session`(
        robot: FxRobot,
    ) {
        workspace()
        toolchainFound = false
        val view = open(robot)
        eventually(robot) {
            assertEquals(
                CargoNote("No cargo found.", listOf(NoteLink.INSTALL, NoteLink.RETRY)),
                view.packages.shownNote,
            )
        }

        robot.interact { link(view, "Install Rust…").fire() }
        assertEquals(listOf(Triple(project, "Install Rust", RUSTUP_INSTALL_COMMAND)), terminalRuns.toList())

        toolchainFound = true
        robot.interact { link(view, "Retry").fire() }
        awaitPackages(robot, view)
        assertEquals(1, forgets.get())
    }

    @Test
    fun `a view showing no cargo loads its packages when the lookup is forgotten from outside`(robot: FxRobot) {
        workspace()
        toolchainFound = false
        val view = open(robot)
        eventually(robot) { assertEquals("No cargo found.", view.packages.shownNote?.text) }

        // Another place's Retry (the rust-analyzer notice) or a new cargo path: no click in this view.
        toolchainFound = true
        forget()

        awaitPackages(robot, view)
    }
}
