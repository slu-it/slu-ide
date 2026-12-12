package dev.sluide.librarycode

import java.nio.file.Files
import java.nio.file.Path

/**
 * The rule by which a file is library code (ADR 0150, 0179); the order is the precedence when several match, except
 * [JAVA_CLASS], which is checked first. The Rust kinds come last, so a Python folder inside a crate's sources reads as
 * the Python kind.
 *
 * The Cargo and rustup kinds match by folder-name shape, as `CARGO_HOME` and `RUSTUP_HOME` can be moved. A project
 * folder that merely looks alike (`registry/src/foo-<hash>/bar`) is not told apart: collateral that Edit Anyway covers.
 */
enum class LibraryKind {
    VIRTUAL_ENV,
    SITE_PACKAGES,
    PYPACKAGES,
    STANDARD_LIBRARY,
    TYPESHED,
    JAVA_CLASS,
    CARGO_REGISTRY,
    CARGO_GIT,
    RUST_STANDARD_LIBRARY,
}

/** Where a library file lies: [root] is the library folder (the venv folder, site-packages, …), [kind] its rule. */
data class LibraryLocation(
    val root: Path,
    val kind: LibraryKind,
) {
    /**
     * For banners: "virtual environment .venv", "site-packages" (or "dist-packages"), "__pypackages__", "Python standard
     * library", "ty's typeshed stubs" (other typeshed folders: "typeshed stubs"), "Java library class",
     * "Cargo crate anyhow-1.0.105", "Cargo git dependency my-lib" (the hash folder's name without its `-<hash>`),
     * "Rust standard library".
     */
    val description: String
        get() =
            when (kind) {
                LibraryKind.VIRTUAL_ENV -> {
                    "virtual environment ${root.fileName}"
                }

                LibraryKind.SITE_PACKAGES -> {
                    root.fileName.toString()
                }

                LibraryKind.PYPACKAGES -> {
                    PYPACKAGES
                }

                LibraryKind.STANDARD_LIBRARY -> {
                    "Python standard library"
                }

                LibraryKind.JAVA_CLASS -> {
                    "Java library class"
                }

                LibraryKind.CARGO_REGISTRY -> {
                    "Cargo crate ${root.fileName}"
                }

                LibraryKind.CARGO_GIT -> {
                    "Cargo git dependency ${gitDependencyName(root)}"
                }

                LibraryKind.RUST_STANDARD_LIBRARY -> {
                    "Rust standard library"
                }

                LibraryKind.TYPESHED -> {
                    if (root.parent?.fileName?.toString() == VENDORED) "ty's typeshed stubs" else "typeshed stubs"
                }
            }
}

/** The dependency's name from a checkout's rev folder `<name>-<hash>/<rev>`; the folder's own name without one. */
private fun gitDependencyName(root: Path): String {
    val hashed = root.parent?.fileName ?: return root.fileName.toString()
    return hashed.toString().dropLast(CARGO_HASH_SUFFIX_LENGTH)
}

private const val PYVENV_CFG = "pyvenv.cfg"
private const val PYPACKAGES = "__pypackages__"
private const val TYPESHED = "typeshed"
private const val VENDORED = "vendored"
private val PACKAGE_FOLDERS = setOf("site-packages", "dist-packages")
private val LIB_FOLDERS = setOf("lib", "lib64")
private val TYPESHED_CHILDREN = setOf("stdlib", "stubs")

/** The `-<16 hex>` Cargo appends to the folder names of registry sources and git checkouts: 17 characters. */
private const val CARGO_HASH_SUFFIX_LENGTH = 17

private val CARGO_HASHED_FOLDER = Regex(""".+-[0-9a-f]{16}""")

/** `library` in `rustlib/src/rust/library`: the names above it, nearest first. */
private val RUSTLIB_SOURCES = listOf("rust", "src", "rustlib")

/** `python3.12`, `python3.13t`: the standard library folder under `lib`. */
private val PYTHON_VERSION_FOLDER = Regex("""python\d+\.\d+[a-z]*""")

/**
 * Tells whether a file is Python library code by its path (ADR 0150). Each [LibraryKind] has its rule, matched on the
 * file's ancestor folders:
 * - [LibraryKind.VIRTUAL_ENV]: the nearest ancestor holding a `pyvenv.cfg` file;
 * - [LibraryKind.SITE_PACKAGES]: the nearest ancestor named `site-packages` or `dist-packages`;
 * - [LibraryKind.PYPACKAGES]: the nearest ancestor named `__pypackages__` (PEP 582);
 * - [LibraryKind.STANDARD_LIBRARY]: the nearest `pythonX.Y` folder in a `lib` or `lib64` folder, or a Windows-style
 *   `Lib` folder beside a `python.exe`;
 * - [LibraryKind.TYPESHED]: the nearest `typeshed` folder in a `vendored` folder (ty's cache) or holding the next
 *   folder `stdlib` or `stubs`;
 * - [LibraryKind.CARGO_REGISTRY]: a crate folder `registry/src/<index host>-<16 hex>/<crate>`;
 * - [LibraryKind.CARGO_GIT]: a checkout's rev folder `git/checkouts/<name>-<16 hex>/<rev>`;
 * - [LibraryKind.RUST_STANDARD_LIBRARY]: a `library` folder in `rustlib/src/rust`.
 *
 * The Cargo and rustup rules match folder names under any `CARGO_HOME` or `RUSTUP_HOME`, not `~/.cargo`.
 *
 * [LibraryKind.JAVA_CLASS] is a file below the Java classes cache folder, checked before everything else (ADR 0179).
 *
 * The first matching rule in [LibraryKind]'s order wins, so a venv's site-packages reads as the venv, and a
 * site-packages inside the standard library folder as site-packages. No file is library code when one of its matching
 * roots is the project folder or contains it: the user opened that library as a project, or keeps the project inside
 * it (an old-style venv holding the sources), and edits it on purpose.
 *
 * Paths are made absolute and normalized, symbolic links are not followed: no I/O but the [isFile] lookups.
 */
object LibraryCode {
    /** The cache folder of library classes fetched from a Java language server (ADR 0179). */
    val JAVA_CLASSES_ROOT: Path = Path.of(System.getProperty("user.home"), ".sluide", "cache", "java-classes")

    /**
     * The library [file] lies in, or null; null too when the library root contains [projectFolder] (or is it). Pure
     * path logic plus [isFile] lookups for pyvenv.cfg. Any thread.
     */
    fun locate(
        file: Path,
        projectFolder: Path?,
        isFile: (Path) -> Boolean = Files::isRegularFile,
        javaClassesRoot: Path = JAVA_CLASSES_ROOT,
    ): LibraryLocation? {
        val absolute = file.toAbsolutePath().normalize()
        val javaRoot = javaClassesRoot.toAbsolutePath().normalize()
        if (absolute != javaRoot &&
            absolute.startsWith(javaRoot)
        ) {
            return LibraryLocation(javaRoot, LibraryKind.JAVA_CLASS)
        }
        val project = projectFolder?.toAbsolutePath()?.normalize()
        val found = mutableMapOf<LibraryKind, Path>()
        var child: Path = absolute
        var folder: Path? = absolute.parent
        while (folder != null) {
            for (kind in kindsOf(folder, child, isFile)) {
                found.putIfAbsent(kind, folder)
            }
            child = folder
            folder = folder.parent
        }
        if (project != null && found.values.any { project.startsWith(it) }) return null
        return LibraryKind.entries.firstNotNullOfOrNull { kind -> found[kind]?.let { LibraryLocation(it, kind) } }
    }

    /**
     * Whether [folder] itself is a library root shown in the explorer: VIRTUAL_ENV (it holds pyvenv.cfg) or PYPACKAGES
     * (named __pypackages__); null otherwise. Any thread.
     */
    fun libraryRootKind(
        folder: Path,
        isFile: (Path) -> Boolean = Files::isRegularFile,
    ): LibraryKind? =
        when {
            folder.fileName?.toString() == PYPACKAGES -> LibraryKind.PYPACKAGES
            isFile(folder.resolve(PYVENV_CFG)) -> LibraryKind.VIRTUAL_ENV
            else -> null
        }

    /** The rules [folder] is the root of, for a file under its [child] folder (or the file itself). */
    private fun kindsOf(
        folder: Path,
        child: Path,
        isFile: (Path) -> Boolean,
    ): List<LibraryKind> {
        val name = folder.fileName?.toString() ?: return emptyList()
        val parentName = folder.parent?.fileName?.toString()
        return buildList {
            if (isFile(folder.resolve(PYVENV_CFG))) add(LibraryKind.VIRTUAL_ENV)
            if (name in PACKAGE_FOLDERS) add(LibraryKind.SITE_PACKAGES)
            if (name == PYPACKAGES) add(LibraryKind.PYPACKAGES)
            if (isStandardLibrary(folder, name, parentName, isFile)) add(LibraryKind.STANDARD_LIBRARY)
            if (name == TYPESHED && (parentName == VENDORED || child.fileName.toString() in TYPESHED_CHILDREN)) {
                add(LibraryKind.TYPESHED)
            }
            if (isCargoRegistryCrate(folder)) add(LibraryKind.CARGO_REGISTRY)
            if (isCargoGitCheckout(folder)) add(LibraryKind.CARGO_GIT)
            if (name == "library" && ancestorNames(folder, 3) == RUSTLIB_SOURCES) add(LibraryKind.RUST_STANDARD_LIBRARY)
        }
    }

    /** The names of the [count] folders above [folder], nearest first. */
    private fun ancestorNames(
        folder: Path,
        count: Int,
    ): List<String?> {
        var ancestor: Path? = folder
        return List(count) {
            ancestor = ancestor?.parent
            ancestor?.fileName?.toString()
        }
    }

    /** `registry/src/<index host>-<hash>/<crate>`: [folder] is the crate. */
    private fun isCargoRegistryCrate(folder: Path): Boolean {
        val (host, src, registry) = ancestorNames(folder, 3).let { Triple(it[0], it[1], it[2]) }
        return host != null && CARGO_HASHED_FOLDER.matches(host) && src == "src" && registry == "registry"
    }

    /** `git/checkouts/<name>-<hash>/<rev>`: [folder] is the rev folder. */
    private fun isCargoGitCheckout(folder: Path): Boolean {
        val (db, checkouts, git) = ancestorNames(folder, 3).let { Triple(it[0], it[1], it[2]) }
        return db != null && CARGO_HASHED_FOLDER.matches(db) && checkouts == "checkouts" && git == "git"
    }

    private fun isStandardLibrary(
        folder: Path,
        name: String,
        parentName: String?,
        isFile: (Path) -> Boolean,
    ): Boolean =
        (PYTHON_VERSION_FOLDER.matches(name) && parentName in LIB_FOLDERS) ||
            (name.equals("lib", ignoreCase = true) && folder.parent?.let { isFile(it.resolve("python.exe")) } == true)
}
