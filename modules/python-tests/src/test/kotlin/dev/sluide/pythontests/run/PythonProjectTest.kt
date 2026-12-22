package dev.sluide.pythontests.run

import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.io.IOException
import java.nio.file.DirectoryIteratorException
import java.nio.file.DirectoryStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class PythonProjectTest {
    @TempDir
    lateinit var tmp: Path

    private val window: Path get() = tmp.toRealPath()

    private fun write(
        relative: String,
        text: String = "",
    ): Path {
        val file = window.resolve(relative)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
        return file
    }

    /** [layout]: files to create, a name ending in `/` is a folder. */
    @ParameterizedTest
    @MethodSource("layouts")
    fun `a path's project gives its python and working folder`(
        layout: List<String>,
        path: String,
        root: String?,
        venv: String?,
        folder: String,
    ) {
        for (entry in layout) {
            if (entry.endsWith("/")) Files.createDirectories(window.resolve(entry)) else write(entry)
        }

        val project = pythonProject(window.resolve(path), window)

        fun expected(relative: String?) = relative?.let { window.resolve(it).normalize() }
        assertEquals(PythonProject(expected(root), expected(venv), expected(folder)!!), project)
    }

    @Test
    fun `the python of a virtual environment must be a runnable file`() {
        val venv = window.resolve(".venv")
        assertFalse(canRunPython(venv), "no python")
        val python = write(".venv/bin/python")
        Files.setPosixFilePermissions(python, PosixFilePermissions.fromString("rw-r--r--"))
        assertFalse(canRunPython(venv), "not executable")
        Files.setPosixFilePermissions(python, PosixFilePermissions.fromString("rwxr-xr-x"))
        assertTrue(canRunPython(venv))
        Files.delete(python)
        Files.createSymbolicLink(python, window.resolve("gone/python3.13"))
        assertFalse(canRunPython(venv), "a dangling link")
        Files.delete(python)
        Files.createDirectories(python)
        assertFalse(canRunPython(venv), "a folder")
    }

    @ParameterizedTest
    @MethodSource("packages")
    fun `pytest is found by the files of the virtual environment`(
        files: Map<String, String>,
        present: Boolean,
    ) {
        for ((name, text) in files) write(".venv/$name", text)

        assertEquals(present, hasPytest(window.resolve(".venv")))
    }

    @Test
    fun `a site-packages that cannot be read holds nothing`() {
        val site = Files.createDirectories(window.resolve(".venv/lib/python3.13/site-packages/pytest")).parent
        Files.setPosixFilePermissions(site, PosixFilePermissions.fromString("---------"))
        try {
            // Root reads it all the same.
            assumeFalse(Files.isReadable(site))

            assertFalse(hasPytest(window.resolve(".venv")))
        } finally {
            Files.setPosixFilePermissions(site, PosixFilePermissions.fromString("rwxr-xr-x"))
        }
    }

    @Test
    fun `a listing that fails on the way holds nothing`() {
        Files.createDirectories(window.resolve(".venv/lib/python3.13/site-packages"))
        val failing =
            object : DirectoryStream<Path> {
                override fun iterator(): MutableIterator<Path> = throw DirectoryIteratorException(IOException("gone"))

                override fun close() {}
            }

        assertFalse(assertDoesNotThrow { hasPytest(window.resolve(".venv")) { failing } })
    }

    @Test
    fun `a folder is named by its last part, the file system root as it is`() {
        assertEquals("my app", displayName(Path.of("/w/my app")))
        assertEquals("/", displayName(Path.of("/")))
    }

    @ParameterizedTest
    @ValueSource(strings = ["pip", "pip-24.0.dist-info", "pipx"])
    fun `pip is there as a package of the virtual environment`(name: String) {
        Files.createDirectories(window.resolve(".venv/lib/python3.13/site-packages/$name"))

        assertEquals(name == "pip", hasPip(window.resolve(".venv")))
    }

    companion object {
        @JvmStatic
        fun layouts() =
            listOf(
                // a uv workspace member: its own pyproject.toml, the venv and lock at the root
                Arguments.of(
                    listOf(
                        "uv.lock",
                        ".venv/pyvenv.cfg",
                        "pyproject.toml",
                        "member/pyproject.toml",
                        "member/t/test_a.py",
                    ),
                    "member/t/test_a.py",
                    "",
                    ".venv",
                    "member",
                ),
                // a folder is looked at itself
                Arguments.of(
                    listOf("uv.lock", ".venv/pyvenv.cfg", "member/pyproject.toml"),
                    "member",
                    "",
                    ".venv",
                    "member",
                ),
                // a nested project keeps its own venv
                Arguments.of(
                    listOf(".venv/pyvenv.cfg", "a/.venv/pyvenv.cfg", "a/t/test_a.py"),
                    "a/t/test_a.py",
                    "a",
                    "a/.venv",
                    "a",
                ),
                // a venv with another name; setup.py and setup.cfg make a working folder
                Arguments.of(listOf("env/pyvenv.cfg", "s/setup.py", "s/test_a.py"), "s/test_a.py", "", "env", "s"),
                Arguments.of(listOf("env/pyvenv.cfg", "s/setup.cfg", "s/test_a.py"), "s/test_a.py", "", "env", "s"),
                // no marker up to the root: the root
                Arguments.of(listOf(".venv/pyvenv.cfg", "t/test_a.py"), "t/test_a.py", "", ".venv", ""),
                // a marker above the root does not count
                Arguments.of(
                    listOf("pyproject.toml", "p/.venv/pyvenv.cfg", "p/test_a.py"),
                    "p/test_a.py",
                    "p",
                    "p/.venv",
                    "p",
                ),
                // pyproject.toml without lock and venv is a project that lacks one
                Arguments.of(listOf("p/pyproject.toml", "p/t/test_a.py"), "p/t/test_a.py", "p", null, "p"),
                // no project: the window folder, whatever setup.py says
                Arguments.of(listOf("s/setup.py", "s/test_a.py"), "s/test_a.py", null, null, ""),
                Arguments.of(listOf("test_a.py"), "test_a.py", null, null, ""),
                Arguments.of(listOf("t/"), "t", null, null, ""),
            )

        private const val SITE = "lib/python3.13/site-packages"

        @JvmStatic
        fun packages() =
            listOf(
                Arguments.of(mapOf("$SITE/pytest/__init__.py" to ""), true),
                Arguments.of(mapOf("lib64/python3.8/site-packages/pytest/__init__.py" to ""), true),
                Arguments.of(mapOf("$SITE/pytest-8.0.0.dist-info/METADATA" to ""), true),
                Arguments.of(mapOf("$SITE/pytest_cov-4.0.dist-info/METADATA" to ""), false),
                Arguments.of(mapOf("$SITE/pytest_timeout/__init__.py" to ""), false),
                Arguments.of(mapOf("$SITE/pytest.py.bak" to ""), false),
                Arguments.of(mapOf("$SITE/pytest-stale.egg-link" to ""), false),
                Arguments.of(mapOf("$SITE/flask-3.0.dist-info/x" to ""), false),
                Arguments.of(mapOf("$SITE/other/pytest-1.dist-info/x" to ""), false),
                Arguments.of(
                    mapOf("$SITE/x" to "", "pyvenv.cfg" to "home = /usr\ninclude-system-site-packages = true\n"),
                    true,
                ),
                Arguments.of(mapOf("$SITE/x" to "", "pyvenv.cfg" to "include-system-site-packages=TRUE"), true),
                Arguments.of(mapOf("$SITE/x" to "", "pyvenv.cfg" to "include-system-site-packages = false\n"), false),
                Arguments.of(mapOf("$SITE/x" to "", "pyvenv.cfg" to "# include-system-site-packages = true\n"), false),
                Arguments.of(mapOf("$SITE/x" to "", "pyvenv.cfg" to "x".repeat(2_000_000)), false),
                Arguments.of(mapOf("$SITE/x" to ""), false),
                // no site-packages of CPython's kind: the runner says what there is
                Arguments.of(mapOf("lib/pypy3.11/site-packages/other/x" to ""), true),
                Arguments.of(emptyMap<String, String>(), true),
            )
    }
}
