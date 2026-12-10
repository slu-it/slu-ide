package dev.sluide.editors.asciidoc.preview

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class IncludeWatchTest {
    /** The watches made, as `FileWatcher.watch` makes them: a folder, its listener, and whether it was closed. */
    private inner class Watch(
        val folder: Path,
        val listener: (List<Path>) -> Unit,
    ) : AutoCloseable {
        var closed = false

        override fun close() {
            closed = true
            log += "close $folder"
        }
    }

    private val watches = mutableListOf<Watch>()

    /** The watch and close calls in order. */
    private val log = mutableListOf<String>()

    private var changes = 0

    private val project = Path.of("/project")
    private val docs = project.resolve("docs")
    private val parts = project.resolve("parts")

    /** The folders that exist on the fake disk. */
    private val folders = mutableSetOf(Path.of("/"), project, docs, parts)

    private val includes =
        IncludeWatch(
            { folder, listener ->
                log += "watch $folder"
                Watch(folder, listener).also { watches += it }
            },
            { changes++ },
            { it in folders },
        )

    private fun open() = watches.filterNot { it.closed }.map { it.folder }

    /** Follows [files], their folders found on the fake disk below [root]. */
    private fun follow(
        files: Set<Path>,
        root: Path = project,
    ) = includes.follow(IncludeFolders.of(files, root) { it in folders })

    /** Tells the open watch of [folder] that [paths] changed. */
    private fun report(
        folder: Path,
        vararg paths: Path,
    ) = watches.filter { it.folder == folder && !it.closed }.forEach { it.listener(paths.toList()) }

    @Test
    fun `each folder of the included files is watched once`() {
        follow(setOf(docs.resolve("a.adoc"), docs.resolve("b.adoc"), parts.resolve("c.adoc")))

        assertEquals(setOf(docs, parts), watches.map { it.folder }.toSet())
        assertEquals(2, watches.size)
    }

    @Test
    fun `a change of an included file renders again, of another file in its folder not`() {
        follow(setOf(docs.resolve("a.adoc")))

        report(docs, docs.resolve("other.adoc"))
        assertEquals(0, changes)

        report(docs, docs.resolve("other.adoc"), docs.resolve("a.adoc"))
        assertEquals(1, changes)
    }

    @Test
    fun `lost events, reported as the folder itself, render again and subscribe again`() {
        follow(setOf(docs.resolve("a.adoc")))

        report(docs, docs)

        assertEquals(1, changes)
        assertEquals(listOf(docs), open())
        assertEquals(2, watches.size)
        report(docs, docs.resolve("a.adoc"))
        assertEquals(2, changes, "the new watch reports")
    }

    /**
     * A folder deleted and created again within one quiet period is reported once, as itself, while it exists again;
     * the `FileWatcher` has dropped its key by then, so only a new `watch` follows the new folder.
     */
    @Test
    fun `a folder reported while it exists is subscribed again before its old watch ends`() {
        follow(setOf(docs.resolve("a.adoc")))
        log.clear()

        report(docs, docs)

        assertEquals(listOf("watch $docs", "close $docs"), log)
    }

    @Test
    fun `a report of files of a folder that is gone keeps the watch until the folder itself is reported`() {
        follow(setOf(docs.resolve("a.adoc")))

        folders.remove(docs)
        report(docs, docs.resolve("a.adoc"))

        assertEquals(listOf(docs), open())
    }

    @Test
    fun `a folder reported gone is watched again on the next follow`() {
        follow(setOf(docs.resolve("a.adoc")))

        folders.remove(docs)
        report(docs, docs)
        assertEquals(emptyList(), open(), "the watcher dropped the gone folder")
        folders.add(docs)
        follow(setOf(docs.resolve("a.adoc")))

        assertEquals(listOf(docs), open())
        report(docs, docs.resolve("a.adoc"))
        assertEquals(2, changes)
    }

    @Test
    fun `a missing folder is waited for in the nearest folder that exists`() {
        val deep = project.resolve("new/deep")
        follow(setOf(deep.resolve("a.adoc"), docs.resolve("b.adoc")))
        assertEquals(setOf(project, docs), open().toSet())

        report(project, project.resolve("other"))
        assertEquals(0, changes)
        report(project, project.resolve("new"))
        assertEquals(1, changes, "the first missing folder was created")

        folders += listOf(project.resolve("new"), deep)
        follow(setOf(deep.resolve("a.adoc"), docs.resolve("b.adoc")))
        assertEquals(setOf(deep, docs), open().toSet())
    }

    @Test
    fun `a file without any folder above it that exists is not watched`() {
        folders.clear()

        follow(setOf(docs.resolve("a.adoc"), Path.of("/")), root = Path.of("/"))

        assertEquals(emptyList(), watches)
    }

    @Test
    fun `a missing folder is not waited for above the root`() {
        folders.remove(docs)

        follow(setOf(docs.resolve("new/a.adoc")), root = docs)

        assertEquals(emptyList(), watches)
    }

    @Test
    fun `the watches follow the latest included files`() {
        follow(setOf(docs.resolve("a.adoc"), parts.resolve("c.adoc")))

        follow(setOf(docs.resolve("b.adoc")))

        assertEquals(listOf(docs), open())
        assertEquals(2, watches.size, "the folder still needed is not watched again")
        report(docs, docs.resolve("a.adoc"))
        assertEquals(0, changes, "a file no longer included")
        report(docs, docs.resolve("b.adoc"))
        assertEquals(1, changes)
    }

    @Test
    fun `a released folder that is needed again is watched again`() {
        follow(setOf(docs.resolve("a.adoc")))
        follow(setOf(parts.resolve("c.adoc")))

        follow(setOf(docs.resolve("a.adoc")))

        assertEquals(listOf(docs), open())
        report(docs, docs.resolve("a.adoc"))
        assertEquals(1, changes)
    }

    @Test
    fun `closing releases every watch`() {
        follow(setOf(docs.resolve("a.adoc"), parts.resolve("c.adoc")))
        assertEquals(listOf(docs, parts), open())

        includes.close()

        assertEquals(emptyList(), open())
        watches.forEach { it.listener(listOf(docs.resolve("a.adoc"))) }
        assertEquals(0, changes, "a late report of a released watch")
    }
}
