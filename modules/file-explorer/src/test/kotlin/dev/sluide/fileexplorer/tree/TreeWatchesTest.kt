package dev.sluide.fileexplorer.tree

import dev.sluide.filewatcher.FileWatcher
import javafx.scene.control.TreeItem
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.createParentDirectories
import kotlin.io.path.deleteRecursively
import kotlin.io.path.moveTo
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.fail
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * The watches of the tree with a real [FileWatcher] on a temporary folder; its callbacks run on the test thread, taken
 * from a queue, so the tree items need no display.
 */
class TreeWatchesTest {
    @TempDir
    lateinit var project: Path

    private val callbacks = LinkedBlockingQueue<Runnable>()
    private val watcher = FileWatcher({ callbacks.add(it) }, 50.milliseconds)
    private val reported = mutableListOf<Set<Path>>()
    private val hidden = TreeItem<Path>()

    /** Runs before each check whether an item is in the tree: a test acts there, inside the watches' own steps. */
    private var beforeShownCheck: (TreeItem<Path>) -> Unit = {}
    private val watches =
        TreeWatches(
            watcher,
            isShown = { item ->
                beforeShownCheck(item)
                generateSequence(item) { it.parent }.last() === hidden
            },
            keepSelection = { it() },
            onFilesChanged = { reported += it },
        )

    @AfterEach
    fun closeWatcher() = watcher.close()

    /** The project folder, compacting and watched as in the view, loaded. */
    private fun openProject(): FileTreeItem =
        FileTreeItem(
            project,
            compact = { true },
            onChildrenAdded = watches::watchChildMiddles,
            onChildrenLoaded = watches::watch,
        ).also {
            hidden.children.add(it)
            it.children
        }

    private fun FileTreeItem.rows() = children.map { (it as FileTreeItem).displayName }

    /** Runs the watcher's callbacks until [condition] holds; fails after 10 seconds. */
    private fun runCallbacksUntil(
        message: String,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + 10.seconds.inWholeNanoseconds
        while (!condition()) {
            if (System.nanoTime() > deadline) fail(message)
            callbacks.poll(50, TimeUnit.MILLISECONDS)?.run()
        }
    }

    /**
     * Runs the watcher's callbacks until none comes for 500 ms, ten times its quiet period: no signal tells that a
     * deletion has been reported by every watch, and a late report would read the tree again after the next change.
     */
    private fun runCallbacksUntilQuiet() {
        while (true) callbacks.poll(500, TimeUnit.MILLISECONDS)?.run() ?: return
    }

    @Test
    fun `a new entry in a middle folder splits the row`() {
        project.resolve("src/main/kotlin").createDirectories()
        val top = openProject()
        assertEquals(listOf("src/main/kotlin"), top.rows())

        project.resolve("src/main/notes.txt").createFile()

        runCallbacksUntil("the row splits") { top.rows() == listOf("src/main") }
    }

    // A new entry in a folder changes its modification time, which the watch of its parent folder reports as a change
    // of it: so the folder holding the new entry is never the first middle folder here, whose parent is always
    // watched, and the middle folders above it are recreated too.

    /**
     * The tests of recreated folders need watches that end with their folder and report its deletion, as on Linux.
     * On macOS the JDK polls by path every 2 s (ADR 0006): a recreated folder keeps its watch, and a deletion and
     * recreation between two polls may not be reported at all, so there is nothing to wait for.
     */
    private fun assumeWatchesEndWithTheirFolder() =
        assumeFalse(System.getProperty("os.name").startsWith("Mac"), "macOS polls by path: watches survive recreation")

    @OptIn(ExperimentalPathApi::class)
    @Test
    fun `middle folders deleted and recreated with the first one, also of a collapsed row, are watched again`() {
        assumeWatchesEndWithTheirFolder()
        project.resolve("gen/src/main").createDirectories()
        project.resolve("other.txt").createFile()
        val top = openProject()
        assertEquals(listOf("gen/src/main", "other.txt"), top.rows())
        val row = top.children.first()
        val gen = project.resolve("gen")

        gen.deleteRecursively()
        project.resolve("gen/src/main").createDirectories()
        runCallbacksUntil("the deletion is reported") { reported.any { gen in it } }
        runCallbacksUntilQuiet()
        assertEquals(listOf("gen/src/main", "other.txt"), top.rows(), "the chain is the same")
        assertSame(row, top.children.first(), "the row is kept")

        project.resolve("gen/src/more.txt").createFile()

        runCallbacksUntil("the row splits") { top.rows() == listOf("gen/src", "other.txt") }
    }

    @OptIn(ExperimentalPathApi::class)
    @Test
    fun `middle folders deleted and recreated below the first one are watched again`() {
        assumeWatchesEndWithTheirFolder()
        project.resolve("a/b/c/d").createDirectories()
        val top = openProject()
        assertEquals(listOf("a/b/c/d"), top.rows())
        val row = top.children.first()
        val b = project.resolve("a/b")

        b.deleteRecursively()
        project.resolve("a/b/c/d").createDirectories()
        runCallbacksUntil("the deletion is reported") { reported.flatten().any { it.startsWith(b) } }
        runCallbacksUntilQuiet()
        assertEquals(listOf("a/b/c/d"), top.rows(), "the chain is the same")
        assertSame(row, top.children.first(), "the row is kept")

        project.resolve("a/b/c/more.txt").createFile()

        runCallbacksUntil("the row splits") { top.rows() == listOf("a/b/c") }
    }

    @Test
    fun `an entry created while a renamed folder is read again and watched anew shows`() {
        project.resolve("sub/inner.txt").createParentDirectories().createFile()
        val top = openProject()
        // Expanded: loaded and watched.
        (top.children.single() as FileTreeItem).children
        // Renamed as the explorer does it: the old watches end, the parent is read again and the new row expanded.
        project.resolve("sub").moveTo(project.resolve("renamed"))
        watches.closeUnder(project.resolve("sub"))
        top.refresh()
        val renamed = top.children.single() as FileTreeItem
        renamed.children
        // The project's watch reports the new name, so the folder is read again and watched anew. An entry created as
        // that begins (its place in the tree checked first) must be read or reported by the new watch, not lost with
        // the old one: the full build caught it between the two once.
        var created = false
        beforeShownCheck = { item ->
            if (item === renamed && !created) {
                created = true
                project.resolve("renamed/later.txt").createFile()
            }
        }

        runCallbacksUntil("the entry created meanwhile shows") { renamed.rows() == listOf("inner.txt", "later.txt") }
    }

    @OptIn(ExperimentalPathApi::class)
    @Test
    fun `an entry created while a recreated folder is read again and watched anew shows`() {
        assumeWatchesEndWithTheirFolder()
        val top = openProject()
        project.deleteRecursively()
        project.createDirectories()
        // The folder's own watch reports it, so it is read again and watched anew. An entry created as the new watch
        // begins (its place in the tree checked once more) must be read or reported by it, not lost in between.
        var checks = 0
        beforeShownCheck = { item ->
            if (item === top && ++checks == 2) project.resolve("later.txt").createFile()
        }

        runCallbacksUntil("the entry created meanwhile shows") { top.rows() == listOf("later.txt") }
    }

    @Test
    fun `a folder that reported only its entries keeps its watch, and with it a change made meanwhile`() {
        val notes = project.resolve("notes.txt").createFile()
        val top = openProject()
        // Edited as the folder's report of the new entry is handled: a watch renewed then would lose the edit.
        var checks = 0
        beforeShownCheck = { item ->
            if (item === top && ++checks == 1) notes.writeText("edited")
        }

        project.resolve("new.txt").createFile()

        runCallbacksUntil("the edit is reported") { reported.any { notes in it } }
    }

    /** Whether the watches' step running now is [step] (`onFolderChanged`, `onMiddleChanged`), by the call stack. */
    private fun inStep(step: String) = Thread.currentThread().stackTrace.any { it.methodName == step }

    @OptIn(ExperimentalPathApi::class)
    @Test
    fun `a deleted compacted folder leaves the watches of its middle folders alone`() {
        assumeWatchesEndWithTheirFolder()
        project.resolve("a/b/c/f.txt").createParentDirectories().createFile()
        val top = openProject()
        assertEquals(listOf("a/b/c"), top.rows())
        // Expanded: its folder is watched, as are the middle folders a and b.
        (top.children.single() as FileTreeItem).children
        // The row's own watch reports its deleted folder; as that is handled, b gets an entry, which b's watch must
        // report. b's report of the deletion, which would read the parent folder again anyway, is dropped (its step
        // fails at once), so that the order of the two reports does not matter.
        var created = false
        var dropped = false
        beforeShownCheck = {
            if (!created && inStep("onFolderChanged")) {
                created = true
                project.resolve("a/b/x").createFile()
            } else if (!dropped && inStep("onMiddleChanged")) {
                dropped = true
                throw IllegalStateException("b's report of the deletion, dropped by the test")
            }
        }

        project.resolve("a/b/c").deleteRecursively()

        runCallbacksUntil("the row shows its new folders") { top.rows() == listOf("a/b") }
    }
}
