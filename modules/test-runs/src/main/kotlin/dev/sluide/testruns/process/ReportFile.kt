package dev.sluide.testruns.process

import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.time.Duration

/**
 * The file a run's command writes its report into, line by line, alone in a folder of its own that only the user can
 * read. It is open for reading from the start and read through [channel] only: what a test does to the file's name
 * (deletes it, puts a pipe in its place) neither blocks nor ends the reading.
 */
internal class ReportFile private constructor(
    private val folder: Path,
    /** The absolute path of the file. */
    val file: Path,
    private val channel: FileChannel,
) {
    private val ending = CountDownLatch(1)
    private val read = CountDownLatch(1)

    /**
     * Reads what is appended on a thread of its own, every [interval], and hands the lines ([ReportLines]) to [onLines]
     * on the JavaFX thread ([dispatch]) in batches ([LineBatches]).
     */
    fun follow(
        interval: Duration,
        startThread: (name: String, task: Runnable) -> Unit,
        dispatch: (Runnable) -> Unit,
        onLines: (List<String>) -> Unit,
    ) {
        val batches = LineBatches(dispatch, onLines)
        val lines = ReportLines(channel, emit = batches::offer)
        startThread("Test run report") {
            try {
                do {
                    // Asked before the read, which then finds everything the ended command wrote.
                    val last = ending.await(interval.inWholeMilliseconds, TimeUnit.MILLISECONDS)
                    lines.readAppended()
                } while (!last)
            } catch (_: IOException) {
                // Deleting closes the file under the read: what was read is all there is.
            } finally {
                read.countDown()
            }
        }
    }

    /**
     * Waits until everything written so far is read; the step that hands over the last lines is posted then. Called
     * once, when the command ended, off the JavaFX thread.
     */
    fun readToEnd() {
        ending.countDown()
        read.await()
    }

    /** Ends the reading and deletes the folder with all a test left in it; may be called again. */
    fun delete() = deleteFolder(folder, channel)

    companion object {
        /**
         * An empty file in a new folder in [parent]; [createFile] creates it, a test one that fails.
         *
         * @throws IOException if they cannot be created; no folder stays then
         */
        fun createIn(
            parent: Path,
            createFile: (folder: Path) -> Path = { Files.createTempFile(it, "report-", null) },
        ): ReportFile {
            var folder: Path? = null
            try {
                folder = Files.createTempDirectory(parent.toAbsolutePath(), "sluide-tests-")
                val file = createFile(folder)
                return ReportFile(folder, file, FileChannel.open(file, READ))
            } catch (e: IOException) {
                if (folder != null) deleteFolder(folder)
                // The JDK's message is the path alone.
                throw IOException("Cannot create a report file in $parent: $e", e)
            }
        }

        @OptIn(ExperimentalPathApi::class)
        private fun deleteFolder(
            folder: Path,
            channel: FileChannel? = null,
        ) {
            try {
                channel?.close()
                // Deletes a link itself, not what it points to.
                folder.deleteRecursively()
            } catch (e: IOException) {
                log.log(System.Logger.Level.WARNING, "The test report folder $folder could not be deleted", e)
            }
        }

        private val log: System.Logger = System.getLogger(ReportFile::class.java.name)
    }
}
