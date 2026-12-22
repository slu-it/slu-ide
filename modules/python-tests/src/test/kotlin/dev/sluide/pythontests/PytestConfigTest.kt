package dev.sluide.pythontests

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

class PytestConfigTest {
    @TempDir
    lateinit var dir: Path

    private fun write(
        path: String,
        content: String,
    ): Path {
        val file = dir.resolve(path)
        file.parent.createDirectories()
        file.writeText(content)
        return file
    }

    /** A project folder below a `pytest.ini` that names the functions `parent`. */
    private fun child(): Path {
        write("pytest.ini", "[pytest]\npython_functions = parent\n")
        return dir.resolve("child").createDirectories()
    }

    private fun functionsOf(path: Path) = pytestNames(path).functions

    private fun assertDefaults(names: PytestNames) {
        assertEquals(PytestNames.DEFAULTS.files, names.files)
        assertEquals(PytestNames.DEFAULTS.classes, names.classes)
        assertEquals(PytestNames.DEFAULTS.functions, names.functions)
    }

    // recordings/config-files.txt, "precedence: all files in one folder, the winner removed step by step"
    @ParameterizedTest
    @ValueSource(ints = [0, 1, 2, 3, 4, 5, 6])
    fun `one folder's files win in pytest's order`(first: Int) {
        val contents =
            listOf(
                "pytest.toml" to "[pytest]\npython_functions = [\"f0\"]\n",
                ".pytest.toml" to "[pytest]\npython_functions = [\"f1\"]\n",
                "pytest.ini" to "[pytest]\npython_functions = f2\n",
                ".pytest.ini" to "[pytest]\npython_functions = f3\n",
                "pyproject.toml" to "[tool.pytest.ini_options]\npython_functions = \"f4\"\n",
                "tox.ini" to "[pytest]\npython_functions = f5\n",
                "setup.cfg" to "[tool:pytest]\npython_functions = f6\n",
            )
        contents.drop(first).forEach { (name, content) -> write(name, content) }

        assertEquals(listOf("f$first"), functionsOf(dir))
    }

    // recordings/config-files.txt, "empty files next to a setup.cfg with settings", "errors in the config";
    // "own" is the file's value, "parent" the folder above, "default" pytest's.
    @ParameterizedTest(name = "{0} {1} -> {2}")
    @MethodSource("configFiles")
    fun `a config file counts, is passed over, or is broken and gives the defaults`(
        name: String,
        content: String,
        expected: String,
    ) {
        val folder = child()
        folder.resolve(name).writeText(content)

        val functions = if (expected == "default") "test" else expected

        assertEquals(listOf(functions), functionsOf(folder))
    }

    // recordings/config-values-and-files.txt, "value syntax (ini_options / ini)"
    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("values")
    fun `a value is split as pytest splits it`(
        name: String,
        content: String,
        files: List<String>,
    ) {
        write(name, content)

        assertEquals(files, pytestNames(dir).files)
    }

    @Test
    fun `a key that the config leaves out keeps its default`() {
        write("pytest.ini", "[pytest]\npython_classes = Check *Suite\naddopts = -q\n")

        val names = pytestNames(dir)

        assertEquals(listOf("Check", "*Suite"), names.classes)
        assertEquals(PytestNames.DEFAULTS.files, names.files)
        assertEquals(PytestNames.DEFAULTS.functions, names.functions)
    }

    @Test
    fun `all three keys are read, in both toml modes`() {
        val expected = listOf("a.py") to listOf("B")
        write("t/pyproject.toml", "[tool.pytest]\npython_files = [\"a.py\"]\npython_classes = [\"B\"]\n")
        write("i/pyproject.toml", "[tool.pytest.ini_options]\npython_files = \"a.py\"\npython_classes = [\"B\"]\n")

        for (folder in listOf("t", "i")) {
            val names = pytestNames(dir.resolve(folder))
            assertEquals(expected, names.files to names.classes, folder)
        }
    }

    @Test
    fun `the search starts at a file's folder, or the folder itself, and goes up`() {
        write("pytest.ini", "[pytest]\npython_functions = top\n")
        write("a/pytest.ini", "[pytest]\npython_functions = inner\n")
        val deep = write("a/b/c/test_x.py", "")

        assertEquals(listOf("inner"), functionsOf(deep))
        assertEquals(listOf("inner"), functionsOf(dir.resolve("a")))
        assertEquals(listOf("inner"), functionsOf(dir.resolve("a/b/not_saved_yet.py")))
        assertEquals(listOf("top"), functionsOf(dir.resolve("other.py")))
        assertEquals(listOf("top"), functionsOf(dir))
    }

    @Test
    fun `without any config the defaults apply`() {
        assertDefaults(pytestNames(write("test_a.py", "")))
    }

    @Test
    fun `a config over one mebibyte gives the defaults and one of exactly that size is read`() {
        val folder = child()
        val head = "[pytest]\npython_functions = own\n#"
        val file = folder.resolve("pytest.ini")

        file.writeText(head + "x".repeat((1 shl 20) - head.length))
        assertEquals(listOf("own"), functionsOf(folder))

        file.writeText(head + "x".repeat((1 shl 20) - head.length + 1))
        assertEquals(listOf("test"), functionsOf(folder))
    }

    @Test
    fun `a file that grew after it was looked at is not read past the limit`() {
        val file = write("pytest.ini", "x".repeat((1 shl 20) + 500))

        assertEquals((1 shl 20) + 1, readConfig(file).size)
    }

    @ParameterizedTest
    @ValueSource(strings = ["pytest.toml", "pyproject.toml", "pytest.ini", "tox.ini", "setup.cfg"])
    @Timeout(30, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `deep nesting, NUL bytes and bad encodings give the defaults`(name: String) {
        val folder = child()
        val file = folder.resolve(name)
        val hostile =
            listOf(
                ("x = " + "[".repeat(200_000)).toByteArray(),
                ("[pytest]\nx = " + "{a = ".repeat(100_000)).toByteArray(),
                byteArrayOf(0, 0, 0, 1, 2, 0),
                byteArrayOf('['.code.toByte(), 0xff.toByte(), 0xfe.toByte(), ']'.code.toByte()),
            )

        for (bytes in hostile) {
            file.writeBytes(bytes)
            assertEquals(listOf("test"), functionsOf(folder), bytes.copyOf(8).contentToString())
        }
    }

    @Test
    fun `too many patterns, or too many characters of them together, give the defaults`() {
        val folder = child()
        val file = folder.resolve("pytest.ini")

        fun read(patterns: String): List<String> {
            file.writeText("[pytest]\npython_functions = $patterns")
            return functionsOf(folder)
        }

        assertEquals(100, read("a ".repeat(100)).size)
        assertEquals(listOf("test"), read("a ".repeat(101)))
        assertEquals(listOf("a".repeat(500)), read("a".repeat(500)))
        assertEquals(listOf("test"), read("a".repeat(501)))
        assertEquals(2, read("a".repeat(250) + " " + "b".repeat(250)).size)
        assertEquals(listOf("test"), read("a".repeat(250) + " " + "b".repeat(251)))
    }

    @Test
    fun `python_files may list many whole paths`() {
        val folder = child()
        val paths = List(12) { "services/billing/tests/unit/check_invoice_$it.py".padStart(47, 'x') }
        folder.resolve("pytest.ini").writeText("[pytest]\npython_files = " + paths.joinToString(" "))

        val names = pytestNames(folder)

        assertEquals(emptyList(), paths.filterNot { names.collects(folder.resolve(it)) })
    }

    @Test
    fun `python_files has its own limits, of each pattern alone`() {
        val folder = child()
        val file = folder.resolve("pytest.ini")

        fun read(patterns: String): List<String> {
            file.writeText("[pytest]\npython_files = $patterns")
            return pytestNames(folder).files
        }

        assertEquals(100, read(("a".repeat(1_000) + " ").repeat(100)).size)
        assertEquals(PytestNames.DEFAULTS.files, read("a ".repeat(101)))
        assertEquals(PytestNames.DEFAULTS.files, read("a".repeat(1_001)))
    }

    @Test
    fun `a folder named like a config file is passed over`() {
        val folder = child()
        folder.resolve("pytest.ini").createDirectories()

        assertEquals(listOf("parent"), functionsOf(folder))
    }

    @Test
    @Timeout(20, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `a named pipe is passed over without opening it`() {
        val folder = child()
        val pipe = folder.resolve("pytest.ini")
        val made = runCatching { ProcessBuilder("mkfifo", pipe.toString()).start().waitFor() == 0 }.getOrDefault(false)
        assumeTrue(made, "mkfifo is not available")

        assertEquals(listOf("parent"), functionsOf(folder))
    }

    @Test
    fun `a link loop is passed over`() {
        val folder = child()
        Files.createSymbolicLink(folder.resolve("pytest.ini"), folder.resolve("tox.ini"))
        Files.createSymbolicLink(folder.resolve("tox.ini"), folder.resolve("pytest.ini"))

        assertEquals(listOf("parent"), functionsOf(folder))
    }

    @Test
    fun `an unchanged file is not read again, a changed time or size is`() {
        val file = write("pytest.ini", "[pytest]\npython_functions = aa\n")
        var reads = 0
        val configs =
            PytestConfigs({
                reads++
                readConfig(it)
            })
        val time = Files.getLastModifiedTime(file)

        assertEquals(listOf("aa"), configs.namesFor(dir).functions)
        assertEquals(listOf("aa"), configs.namesFor(dir).functions)
        assertEquals(1, reads)

        file.writeText("[pytest]\npython_functions = bb\n")
        Files.setLastModifiedTime(file, FileTime.fromMillis(time.toMillis() + 5_000))
        assertEquals(listOf("bb"), configs.namesFor(dir).functions)
        assertEquals(2, reads)

        file.writeText("[pytest]\npython_functions = ccc\n")
        Files.setLastModifiedTime(file, FileTime.fromMillis(time.toMillis() + 5_000))
        assertEquals(listOf("ccc"), configs.namesFor(dir).functions)
        assertEquals(3, reads)
    }

    @Test
    fun `a file that cannot be read gives the defaults and is tried again`() {
        val folder = child()
        folder.resolve("pytest.ini").writeText("[pytest]\npython_functions = own\n")
        var reads = 0
        val configs =
            PytestConfigs({
                reads++
                throw IOException("no permission")
            })

        repeat(2) { assertDefaults(configs.namesFor(folder)) }

        assertEquals(2, reads)
    }

    @Test
    fun `a file without pytest settings is not read again either`() {
        write("tox.ini", "[tox]\n")
        var reads = 0
        val configs =
            PytestConfigs({
                reads++
                readConfig(it)
            })

        repeat(2) { assertDefaults(configs.namesFor(dir)) }

        assertEquals(1, reads)
    }

    @Test
    fun `the cache drops the file used longest ago`() {
        val folders = listOf("a", "b", "c").map { write("$it/pytest.ini", "").parent }
        val read = mutableListOf<String>()
        val configs =
            PytestConfigs({
                read.add(it.parent.fileName.toString())
                readConfig(it)
            }, capacity = 2)
        val (a, b, c) = folders

        listOf(a, b, a, c, a, b).forEach(configs::namesFor)

        assertEquals(listOf("a", "b", "c", "b"), read)
    }

    companion object {
        @JvmStatic
        fun configFiles(): List<Arguments> {
            fun row(
                name: String,
                content: String,
                expected: String,
            ) = Arguments.of(name, content, expected)

            val own = "python_functions = own\n"
            return listOf(
                row("pytest.toml", "", "default"),
                row(".pytest.toml", "", "default"),
                row("pytest.ini", "", "default"),
                row(".pytest.ini", "", "default"),
                row("pytest.ini", "[other]\n$own", "default"),
                row("pytest.toml", "[pytest]\npython_functions = [\"own\"]\n", "own"),
                row("pytest.ini", "[pytest]\n$own", "own"),
                row("pytest.ini", "\uFEFF[pytest]\n$own", "own"),
                row("pyproject.toml", "", "parent"),
                row("pyproject.toml", "[project]\nname = \"x\"\n", "parent"),
                row("pyproject.toml", "[tool.ruff]\nline-length = 1\n", "parent"),
                row("pyproject.toml", "[tool.pytest]\n", "parent"),
                row("pyproject.toml", "[tool.pytest]\npython_functions = [\"own\"]\n", "own"),
                row("pyproject.toml", "[tool.pytest.ini_options]\npython_functions = \"own\"\n", "own"),
                row("pyproject.toml", "[tool.pytest.ini_options]\n", "default"),
                row(
                    "pyproject.toml",
                    "[tool.pytest]\npython_functions = [\"own\"]\n[tool.pytest.ini_options]\n",
                    "own",
                ),
                row("tox.ini", "", "parent"),
                row("tox.ini", "[tox]\n$own", "parent"),
                row("tox.ini", "[tool:pytest]\n$own", "parent"),
                row("tox.ini", "[pytest]\n$own", "own"),
                row("setup.cfg", "", "parent"),
                row("setup.cfg", "[metadata]\nname = x\n", "parent"),
                row("setup.cfg", "[tool:pytest]\n$own", "own"),
                row("setup.cfg", "[tool:pytest]\n$own[pytest]\n", "own"),
                row("setup.cfg", "[pytest]\n$own", "default"),
                // broken files
                row("pyproject.toml", "[tool.pytest", "default"),
                row("pyproject.toml", "\uFEFF[tool.pytest.ini_options]\npython_functions = \"own\"\n", "default"),
                row("pytest.toml", "[pytest", "default"),
                row("pytest.toml", "x = 1\n", "default"),
                row("pytest.ini", "python_functions = own\n", "default"),
                row("tox.ini", "[tox]\na = 1\na = 2\n", "default"),
                row("tox.ini", "[a]\n[a]\n", "default"),
                row("tox.ini", "[]\n", "default"),
                row("tox.ini", "[tox]\nno separator\n", "default"),
                row("tox.ini", "[tox]\n    continued\n", "default"),
                row("setup.cfg", "no section\n", "default"),
                row("pytest.ini", "[pytest]\npython_functions = \"own\n", "default"),
                row("pytest.ini", "[pytest]\npython_functions = own\\\n", "default"),
                // wrong types
                row("pytest.toml", "pytest = 1\n", "default"),
                row("pytest.toml", "[pytest]\npython_functions = \"own\"\n", "default"),
                row("pytest.toml", "[pytest]\npython_functions = [1]\n", "default"),
                row("pyproject.toml", "tool = 1\n", "default"),
                row("pyproject.toml", "[tool]\npytest = 1\n", "default"),
                row("pyproject.toml", "[tool.pytest]\nini_options = 1\n", "default"),
                row("pyproject.toml", "[tool.pytest]\npython_functions = \"own\"\n", "default"),
                row("pyproject.toml", "[tool.pytest.ini_options]\npython_functions = [1]\n", "default"),
                row("pyproject.toml", "[tool.pytest.ini_options]\npython_functions = {a = \"own\"}\n", "default"),
                row(".pytest.toml", "[pytest]\npython_functions = [\"own\"]\n", "own"),
                row(
                    "pyproject.toml",
                    "[tool.pytest]\npython_functions = [\"own\"]\n[tool.pytest.ini_options]\naddopts = \"-q\"\n",
                    "default",
                ),
                row(
                    "pyproject.toml",
                    "[tool.pytest]\nx = 1\n[tool.pytest.ini_options]\npython_functions = \"own\"\n",
                    "default",
                ),
            )
        }

        @JvmStatic
        fun values(): List<Arguments> {
            fun toml(
                value: String,
                vararg files: String,
            ) = Arguments.of("pyproject.toml", "[tool.pytest.ini_options]\npython_files = $value\n", files.toList())

            fun ini(
                lines: String,
                vararg files: String,
            ) = Arguments.of("pytest.ini", "[pytest]\n$lines\n", files.toList())

            val defaults = PytestNames.DEFAULTS.files.toTypedArray()
            return listOf(
                toml("\"a.py  b.py\"", "a.py", "b.py"),
                toml("[\"a.py\", \"b c.py\"]", "a.py", "b c.py"),
                toml("\"\"\"\na.py\nb.py\n\"\"\"", "a.py", "b.py"),
                toml("\"'a b.py' c.py\"", "a b.py", "c.py"),
                toml("\"\""),
                toml("[]"),
                toml("\"a.py,b.py\"", "a.py,b.py"),
                toml("5", "5"),
                toml("true", "True"),
                ini("python_files = a.py b.py", "a.py", "b.py"),
                ini(
                    "python_files =\n    a.py\n    # comment\n    ; comment\n    b.py  # c2",
                    "a.py",
                    "b.py",
                    "#",
                    "c2",
                ),
                ini("python_files = a.py\n\n    b.py", "a.py", "b.py"),
                ini("python_files = \"a b.py\" c.py", "a b.py", "c.py"),
                ini("python_files: a.py", "a.py"),
                ini("python_files: a=b.py", "a=b.py"),
                ini("python_files = a:b.py", "a:b.py"),
                ini("python_files = a.py ; b.py", "a.py", ";", "b.py"),
                ini("python_files = a\\\\b.py", "a\\b.py"),
                ini("python_files = a\\b.py", "ab.py"),
                ini("python_files = 'a\\b.py'", "a\\b.py"),
                ini("python_files = \"a\\\"\\b.py\"", "a\"\\b.py"),
                ini("python_files = a'b c'd.py \"\"", "ab cd.py", ""),
                ini("Python_Files = a.py", *defaults),
                ini("python_files = %(x)s.py", "%(x)s.py"),
                ini("python_files=a.py\r\nx=1\r", "a.py"),
                ini("[other] ; trailing\npython_files = a.py", *defaults),
                Arguments.of("pytest.ini", "[pytest] # c\npython_files = a.py\n", listOf("a.py")),
                Arguments.of("pytest.ini", "[pytest] ; c\npython_files = a.py\n", listOf("a.py")),
                ini("python_files = a.py\n[b", "a.py", "[b"),
                ini("= x\npython_files = a.py", "a.py"),
                ini(": x\npython_files = a.py", "a.py"),
                ini("python_files = 'a\\\\b.py'", "a\\\\b.py"),
                ini("python_files = \"a\\\\b.py\"", "a\\b.py"),
            )
        }
    }
}
