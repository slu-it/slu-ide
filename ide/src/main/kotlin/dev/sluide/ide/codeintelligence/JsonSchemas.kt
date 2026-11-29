package dev.sluide.ide.codeintelligence

import dev.sluide.jsonschema.DocumentHints
import dev.sluide.jsonschema.DownloadResult
import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaChoice
import dev.sluide.jsonschema.SchemaMatcher
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import dev.sluide.jsonyaml.JsonDocument
import dev.sluide.jsonyaml.RootHints
import dev.sluide.jsonyaml.isYamlFile
import dev.sluide.jsonyaml.jsonDialectOf
import dev.sluide.projectdata.ProjectDataStore
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** The longest text (in characters) that JSON and YAML editors check, complete, hover and report schemas for. */
internal const val SCHEMA_TEXT_LIMIT = 5 * 1024 * 1024

/** The per-file schema choices (ADR 0200); a choice of no schema is `SchemaChoice(null)`. */
interface SchemaChoices {
    operator fun get(file: Path): SchemaChoice?

    /** Sets the choice of [file], removes it for null; tells the listeners. */
    fun set(
        file: Path,
        choice: SchemaChoice?,
    )

    /** Calls [listener] with the file after each change until the handle is closed. */
    fun addListener(listener: (Path) -> Unit): AutoCloseable

    /**
     * Tells the choices that [folder] is a project folder of a window, until the handle is closed; the choices of the
     * files inside it are kept with the project. The choices kept in memory ignore it.
     */
    fun addProjectFolder(folder: () -> Path?): AutoCloseable = AutoCloseable {}

    /**
     * Drops what the choices remember of [path] and everything under it, after the per-file project data of those
     * files moved or was deleted; the next [get] reads it again. The choices that remember nothing ignore it.
     */
    fun forgetUnder(path: Path) {}
}

/** The choices kept in memory for the run of the app. */
class InMemorySchemaChoices : SchemaChoices {
    private val choices = ConcurrentHashMap<Path, SchemaChoice>()
    private val listeners = CopyOnWriteArrayList<(Path) -> Unit>()

    override fun get(file: Path): SchemaChoice? = choices[file]

    override fun set(
        file: Path,
        choice: SchemaChoice?,
    ) {
        if (choice == null) choices.remove(file) else choices[file] = choice
        listeners.forEach { it(file) }
    }

    override fun addListener(listener: (Path) -> Unit): AutoCloseable {
        listeners += listener
        return AutoCloseable { listeners -= listener }
    }
}

/** How the download of one schema stands; a schema without a state is not being downloaded. */
internal sealed interface DownloadState {
    data object Running : DownloadState

    data class Failed(
        val message: String,
    ) : DownloadState
}

/** The downloads started by a click, one per schema at a time, with their state for the banner. */
internal class SchemaDownloads(
    private val download: (SchemaRef, () -> Boolean) -> DownloadResult,
) {
    private val states = ConcurrentHashMap<String, DownloadState>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    val listenerCount: Int get() = listeners.size

    /** Calls [listener] on the download thread each time one ends, until the handle is closed. */
    fun addListener(listener: () -> Unit): AutoCloseable {
        listeners += listener
        return AutoCloseable { listeners -= listener }
    }

    /** Tells the listeners that a download or an update ended. */
    fun tellEnded() = listeners.forEach { it() }

    fun stateOf(ref: SchemaRef): DownloadState? = states[ref.id]

    /** Starts the download of [ref] on a virtual thread, calls [done] when it ended; nothing while one runs. */
    fun start(
        ref: SchemaRef,
        done: () -> Unit,
    ) {
        var started = false
        states.compute(ref.id) { _, old ->
            if (old == DownloadState.Running) {
                old
            } else {
                started = true
                DownloadState.Running
            }
        }
        if (!started) return
        Thread.startVirtualThread {
            val result =
                try {
                    download(ref) { false }
                } catch (_: Exception) {
                    DownloadResult(false, "The download failed.")
                }
            if (result.ok) states.remove(ref.id) else states[ref.id] = DownloadState.Failed(result.message)
            tellEnded()
            done()
        }
    }
}

/**
 * The JSON Schema state of the app (ADR 0200): the [store] with the bundle and `~/.sluide/schemas`, the catalog, the
 * per-file [choices] and the downloads of the banners. [schemasFor] is the only place that decides which schema a
 * document has; the diagnostics, completion, hover and status sources all ask it.
 */
@Component
class JsonSchemas internal constructor(
    val store: SchemaStore,
    val catalog: SchemaCatalog,
    val choices: SchemaChoices,
    /** The copies Open Schema makes of bundled and downloaded schemas. */
    val copies: SchemaCopies,
    private val update: (() -> Boolean) -> DownloadResult = store::updateAll,
    download: (SchemaRef, () -> Boolean) -> DownloadResult,
) {
    @Autowired
    constructor(projectData: ProjectDataStore) : this(
        SchemaStore(Path.of(System.getProperty("user.home"), ".sluide", "schemas")),
        SchemaCatalog(),
        projectData,
        SchemaCopies.default(),
    )

    private constructor(
        store: SchemaStore,
        catalog: SchemaCatalog,
        projectData: ProjectDataStore,
        copies: SchemaCopies,
    ) : this(store, catalog, ProjectSchemaChoices(projectData, catalog), copies, download = store::download)

    /** With the choices kept in memory, for the tests of the windows and the sources. */
    constructor(store: SchemaStore, copies: SchemaCopies) :
        this(store, SchemaCatalog(), InMemorySchemaChoices(), copies, download = store::download)

    private val matcher = SchemaMatcher(catalog, store)

    /** Registers a window's project folder: the choices of the files inside it are kept with that project. */
    fun addProjectFolder(folder: () -> Path?): AutoCloseable = choices.addProjectFolder(folder)

    internal val downloads = SchemaDownloads(download)

    /** Calls [listener] on a virtual thread each time a download ends, done or failed, until the handle is closed. */
    fun onDownloaded(listener: () -> Unit): AutoCloseable = downloads.addListener(listener)

    /**
     * Fetches every downloaded schema again ([SchemaStore.updateAll]; [cancelled] stops it, the old files stay), then
     * tells the listeners of [onDownloaded] as a download does. Off the FX thread; a crash is a plain message.
     */
    fun updateAll(cancelled: () -> Boolean): DownloadResult {
        val result =
            try {
                update(cancelled)
            } catch (_: Exception) {
                DownloadResult(false, "The update failed.")
            }
        downloads.tellEnded()
        return result
    }

    private val choiceListenerCount = AtomicInteger()

    /** Calls [listener] with the file after each choice change, from any window, until the handle is closed. */
    fun onChoiceChanged(listener: (Path) -> Unit): AutoCloseable {
        val handle = choices.addListener(listener)
        choiceListenerCount.incrementAndGet()
        val closed = AtomicBoolean()
        return AutoCloseable {
            if (closed.compareAndSet(false, true)) {
                handle.close()
                choiceListenerCount.decrementAndGet()
            }
        }
    }

    /** How many listeners wait for a choice to change (a window each); for the tests of the windows' lifecycle. */
    internal val choiceListeners: Int get() = choiceListenerCount.get()

    /** How many listeners wait for a download to end (a window each); for the tests of the windows' lifecycle. */
    internal val downloadListeners: Int get() = downloads.listenerCount

    /** The schema of each of [docs] of [file] (null: none), the choice of the file first. [root]: the project folder. */
    fun schemasFor(
        file: Path,
        text: String,
        docs: List<JsonDocument>,
        root: Path?,
        choice: SchemaChoice? = choices[file],
    ): List<SchemaRef?> = schemasForHints(file, text, docs.map { DocumentHints.of(it) }, root, choice)

    /**
     * As [schemasFor] for a text without a tree (typed text is usually invalid): the hints are read from the text
     * itself, the `$schema` of JSON and the `apiVersion` and `kind` of each YAML document.
     */
    internal fun schemasWithoutTree(
        file: Path,
        text: String,
        root: Path?,
        choice: SchemaChoice? = choices[file],
    ): List<SchemaRef?> {
        val hints =
            if (isYamlFile(file)) {
                RootHints.yaml(text).map { (apiVersion, kind) -> DocumentHints(null, apiVersion, kind) }
            } else {
                listOf(DocumentHints(RootHints.json(text, jsonDialectOf(file)), null, null))
            }
        return schemasForHints(file, text, hints, root, choice)
    }

    /**
     * As [schemasFor] for given hints: for a text too large to read. [root] counts only for a file inside it; a file
     * outside the project folder (or any project) reads the schema next to it, as without a project. [choice] is the
     * file's, as the caller read it once; by default it is read here.
     */
    internal fun schemasForHints(
        file: Path,
        text: String,
        hints: List<DocumentHints>,
        root: Path?,
        choice: SchemaChoice? = choices[file],
    ): List<SchemaRef?> {
        val inside = root?.takeIf { file.toAbsolutePath().normalize().startsWith(it.toAbsolutePath().normalize()) }
        return matcher.match(file, text, hints, choice?.let(::downloadedNow), inside)
    }

    /** A chosen catalog entry stored as not available is downloaded now when the cache holds it. */
    private fun downloadedNow(choice: SchemaChoice): SchemaChoice {
        val ref = choice.ref ?: return choice
        return if (ref.source == SchemaOrigin.NOT_AVAILABLE && store.isAvailable(ref)) {
            SchemaChoice(ref.copy(source = SchemaOrigin.DOWNLOADED))
        } else {
            choice
        }
    }
}
