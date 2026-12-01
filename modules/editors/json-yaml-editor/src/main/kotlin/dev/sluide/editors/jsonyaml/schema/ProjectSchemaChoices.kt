package dev.sluide.editors.jsonyaml.schema

import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaChoice
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.projectdata.ProjectDataStore
import java.nio.file.Path
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The per-file schema choices kept with the project (ADR 0200): in the file's data of the [ProjectDataStore], the
 * field `jsonSchema` as `{"id": "<ref.id>"}` for a schema or `{"none": true}` for No Schema; Use Automatic removes it.
 * The project of a file is the deepest of the folders that windows registered ([addProjectFolder]); a file inside none
 * keeps its choice in memory for the run of the app. A file's choice is read from the store once (the store scans and
 * parses every project file under its lock, and the sources ask per edit) and then remembered, with "nothing stored";
 * [set] updates it, and the explorer's moves and deletes call [forgetUnder] because the store re-keys per-file data
 * then. An id the catalog does not know counts as no choice and stays in the file.
 */
internal class ProjectSchemaChoices(
    private val store: ProjectDataStore,
    private val catalog: SchemaCatalog,
    /** Called after a read of the store, before its result is remembered; the tests pause here. */
    private val afterRead: () -> Unit = {},
) : SchemaChoices {
    private val known: Map<String, SchemaRef> by lazy {
        (catalog.entries() + catalog.kubernetesKinds()).associateBy { it.id }
    }

    private val folders = CopyOnWriteArrayList<() -> Path?>()
    private val listeners = CopyOnWriteArrayList<(Path) -> Unit>()
    private val inMemory = ConcurrentHashMap<Path, SchemaChoice>()

    /** A file as one project's data holds it: the project of a file changes as windows open and close. */
    private data class Stored(
        val project: Path,
        val file: Path,
    )

    /** What the store holds for files of projects; an empty value is "nothing stored". */
    private val remembered = ConcurrentHashMap<Stored, Optional<SchemaChoice>>()

    override fun get(file: Path): SchemaChoice? {
        val project = projectOf(file) ?: return inMemory[key(file)]
        val stored = Stored(project, key(file))
        remembered[stored]?.let { return it.orElse(null) }
        val value = Optional.ofNullable(read(file, project))
        afterRead()
        // A set that came meanwhile wins: its plain put is newer than what this read saw.
        return (remembered.putIfAbsent(stored, value) ?: value).orElse(null)
    }

    private fun read(
        file: Path,
        project: Path,
    ): SchemaChoice? {
        val field = store.fileData(file, project)?.get(FIELD) ?: return null
        if (field.get(NONE)?.takeIf { it.isBoolean }?.booleanValue() == true) return SchemaChoice(null)
        val id = field.get(ID)?.takeIf { it.isString }?.stringValue() ?: return null
        return known[id]?.let(::SchemaChoice)
    }

    override fun set(
        file: Path,
        choice: SchemaChoice?,
    ) {
        val project = projectOf(file)
        if (project == null) {
            if (choice == null) inMemory.remove(key(file)) else inMemory[key(file)] = choice
        } else {
            store.updateFileData(file, project) { data ->
                val ref = choice?.ref
                when {
                    choice == null -> data.remove(FIELD)
                    ref == null -> data.putObject(FIELD).put(NONE, true)
                    else -> data.putObject(FIELD).put(ID, ref.id)
                }
            }
            remembered[Stored(project, key(file))] = Optional.ofNullable(choice)
        }
        listeners.forEach { it(file) }
    }

    override fun addListener(listener: (Path) -> Unit): AutoCloseable {
        listeners += listener
        return AutoCloseable { listeners -= listener }
    }

    override fun addProjectFolder(folder: () -> Path?): AutoCloseable {
        folders += folder
        return AutoCloseable { folders -= folder }
    }

    override fun forgetUnder(path: Path) {
        val from = key(path)
        remembered.keys.removeIf { it.file.startsWith(from) }
    }

    /** The deepest registered project folder that [file] lies in. */
    private fun projectOf(file: Path): Path? {
        val target = key(file)
        return folders
            .mapNotNull { it() }
            .map { it.toAbsolutePath().normalize() }
            .filter { target.startsWith(it) }
            .maxByOrNull { it.nameCount }
    }

    private fun key(file: Path): Path = file.toAbsolutePath().normalize()

    private companion object {
        const val FIELD = "jsonSchema"
        const val ID = "id"
        const val NONE = "none"
    }
}
