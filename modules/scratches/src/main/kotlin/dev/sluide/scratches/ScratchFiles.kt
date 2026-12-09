package dev.sluide.scratches

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions

private val log = System.getLogger(ScratchFiles::class.java.name)

private const val MAX_BASE_NAME = 60

/**
 * A file-name-safe base name from [name] (a database object's name, say): `/ \ : * ? " < > |` and control characters
 * become `_`, leading dots and trailing dots and spaces are dropped, at most 60 code points stay (a surrogate pair is
 * never split); `scratch` when nothing is left.
 */
fun safeBaseName(name: String): String =
    name
        .map { if (it.code < 0x20 || it.code == 0x7F || it in "/\\:*?\"<>|") '_' else it }
        .joinToString("")
        .trimStart('.')
        .let { it.substring(0, it.offsetByCodePoints(0, minOf(it.codePointCount(0, it.length), MAX_BASE_NAME))) }
        .trimEnd('.', ' ')
        .ifEmpty { "scratch" }

/**
 * A kind of scratch file offered by the picker: its shown [name] and the [extension] of new files (without dot).
 * An [encrypted] type asks for a password first; the app creates its files with encrypted bytes.
 */
data class ScratchType(
    val name: String,
    val extension: String,
    val encrypted: Boolean = false,
)

/** The types the picker offers, in this order. */
val SCRATCH_TYPES: List<ScratchType> =
    listOf(
        ScratchType("Plain Text", "txt"),
        ScratchType("Markdown", "md"),
        ScratchType("AsciiDoc", "adoc"),
        ScratchType("JSON", "json"),
        ScratchType("YAML", "yaml"),
        ScratchType("XML", "xml"),
        ScratchType("HTML", "html"),
        ScratchType("CSS", "css"),
        ScratchType("JavaScript", "js"),
        ScratchType("TypeScript", "ts"),
        ScratchType("Kotlin", "kt"),
        ScratchType("Kotlin Script", "kts"),
        ScratchType("Java", "java"),
        ScratchType("JShell", "jsh"),
        ScratchType("Python", "py"),
        ScratchType("Shell Script", "sh"),
        ScratchType("SQL", "sql"),
        ScratchType("HTTP Request", "http"),
        ScratchType("TOML", "toml"),
        ScratchType("Properties", "properties"),
        ScratchType("CSV", "csv"),
        ScratchType("Mermaid", "mmd"),
        ScratchType("PlantUML", "puml"),
        ScratchType("KQL", "kql"),
        ScratchType("Bicep", "bicep"),
    )

/**
 * The encrypted types, not in [SCRATCH_TYPES]: the picker lists them after the plain ones, and the app asks for a
 * password to create one.
 */
val ENCRYPTED_SCRATCH_TYPES: List<ScratchType> =
    listOf(
        ScratchType("Plain Text (encrypted)", "txt.sluenc", encrypted = true),
        ScratchType("Markdown (encrypted)", "md.sluenc", encrypted = true),
        ScratchType("AsciiDoc (encrypted)", "adoc.sluenc", encrypted = true),
        ScratchType("JSON (encrypted)", "json.sluenc", encrypted = true),
        ScratchType("YAML (encrypted)", "yaml.sluenc", encrypted = true),
    )

/**
 * The scratch files in one folder shared by all project windows (`~/.sluide/scratches`): new files named by the lowest
 * free number, empty or generated (ADR 0114), and the deletion of empty ones. Plain file IO on the calling thread;
 * the files are tiny.
 */
@Component
class ScratchFiles(
    folder: Path,
) {
    @Autowired
    constructor() : this(Path.of(System.getProperty("user.home"), ".sluide", "scratches"))

    /** The scratches folder, absolute and normalized. */
    val folder: Path = folder.toAbsolutePath().normalize()

    /**
     * The type chosen last in this run of the app, preselected by the picker; in memory only. [create] with a type
     * sets it; for an encrypted type (created through the bytes overload) the app sets it itself.
     */
    @Volatile
    var lastType: ScratchType? = null

    /**
     * The generator chosen last in this run of the app, preselected by the generator picker; in memory only. Set by
     * the caller that generated and created the file (ADR 0114).
     */
    @Volatile
    var lastGenerator: ScratchGenerator? = null

    /** Creates the folder (and parents) if missing. Throws IOException. */
    fun ensureFolder() {
        Files.createDirectories(folder)
    }

    /** Creates an empty new file `scratch.<ext>`, `scratch_<n>.<ext>`, ... of [type] (see below). Sets [lastType]. */
    fun create(type: ScratchType): Path {
        require(!type.encrypted) { "An encrypted scratch is created with its encrypted bytes" }
        return create("scratch", type.extension).also { lastType = type }
    }

    /**
     * Creates a new file `<baseName>.<extension>`, else `<baseName>_<n>.<extension>` with the lowest free n >= 1, with
     * CREATE_NEW, and writes [content] to it as UTF-8 through the channel that created it; a name taken meanwhile
     * (another window was faster, or a case-insensitive twin) tries the next. A file whose writing fails is deleted
     * again before the exception is thrown.
     */
    fun create(
        baseName: String,
        extension: String,
        content: String = "",
    ): Path = create(baseName, extension, content.toByteArray(Charsets.UTF_8))

    /**
     * Like the String version, but writes [bytes] as they are (an encrypted scratch). Does not touch [lastType]. With
     * [ownerOnly] the file is created readable and writable by its owner only (`rw-------`) where the file system has
     * POSIX permissions; elsewhere as usual.
     */
    fun create(
        baseName: String,
        extension: String,
        bytes: ByteArray,
        ownerOnly: Boolean = false,
    ): Path {
        val attributes =
            if (ownerOnly && folder.fileSystem.supportedFileAttributeViews().contains("posix")) {
                arrayOf(PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
            } else {
                emptyArray()
            }
        ensureFolder()
        var number = 0
        while (true) {
            val name = if (number == 0) "$baseName.$extension" else "${baseName}_$number.$extension"
            val path = folder.resolve(name)
            val channel =
                try {
                    Files.newByteChannel(
                        path,
                        setOf(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
                        *attributes,
                    )
                } catch (_: FileAlreadyExistsException) {
                    number++
                    continue
                }
            try {
                channel.use {
                    val buffer = ByteBuffer.wrap(bytes)
                    while (buffer.hasRemaining()) it.write(buffer)
                }
            } catch (e: IOException) {
                try {
                    Files.deleteIfExists(path)
                } catch (suppressed: IOException) {
                    e.addSuppressed(suppressed)
                }
                throw e
            }
            return path
        }
    }

    /** Whether [path] (made absolute and normalized) is strictly below [folder]; false for the folder itself. */
    fun contains(path: Path): Boolean {
        val normalized = path.toAbsolutePath().normalize()
        return normalized != folder && normalized.startsWith(folder)
    }

    /** Whether [changed] names only files below [folder] or the folder itself; `false` for none (a manual refresh). */
    fun onlyScratches(changed: Collection<Path>): Boolean =
        changed.isNotEmpty() && changed.all { contains(it) || it.toAbsolutePath().normalize() == folder }

    /** Deletes [path] if it is contained, a regular file (links not followed) and empty; says whether it did. */
    fun deleteIfEmpty(path: Path): Boolean = deleteChecked(path) { Files.size(it) == 0L }

    /**
     * Deletes [path] if it is contained, a regular file (links not followed), named `*.sluenc` (any case) and its
     * current bytes equal [expected] (the ciphertext the caller last read or wrote, so a file changed meanwhile
     * stays); says whether it did. The caller has established that the decrypted content is empty.
     */
    fun deleteIfEncryptedEmpty(
        path: Path,
        expected: ByteArray,
    ): Boolean =
        deleteChecked(path) {
            it.fileName.toString().endsWith(".sluenc", ignoreCase = true) &&
                Files.readAllBytes(it).contentEquals(expected)
        }

    private fun deleteChecked(
        path: Path,
        wanted: (Path) -> Boolean,
    ): Boolean {
        if (!contains(path)) return false
        val file = path.toAbsolutePath().normalize()
        return try {
            // A symlinked subfolder must not lead out of the folder.
            file.parent.toRealPath().startsWith(folder.toRealPath()) &&
                Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) &&
                wanted(file) &&
                Files.deleteIfExists(file)
        } catch (_: NoSuchFileException) {
            false
        } catch (e: IOException) {
            log.log(System.Logger.Level.WARNING, "Cannot delete the scratch file $file", e)
            false
        }
    }
}
