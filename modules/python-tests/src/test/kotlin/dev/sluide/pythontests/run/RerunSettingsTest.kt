package dev.sluide.pythontests.run

import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a rerun passes pytest so that it is set up as the first run was. */
internal class RerunSettingsTest {
    @TempDir
    lateinit var tmp: Path

    private val root: Path get() = tmp.toRealPath().resolve("p")

    private fun write(
        relative: String,
        text: String = "",
    ): Path {
        val file = root.resolve(relative).normalize()
        Files.createDirectories(file.parent)
        return Files.writeString(file, text)
    }

    @ParameterizedTest
    @CsvSource(
        "pytest.ini, true",
        "tox.ini,    false",
    )
    fun `a run with a config file passes it and its rootdir, unless it is gone`(
        name: String,
        there: Boolean,
    ) {
        val file = write("m/test_a.py")
        val inifile = root.resolve(name)
        if (there) write(name)

        val options = rerunSettings(RunSettings(inifile, root, root), listOf(file))

        assertEquals(if (there) listOf("-c$inifile", "--rootdir=$root") else emptyList(), options)
    }

    // The files are relative to the rootdir; the config is what lies there, with its text ("\\n" a new line).
    @ParameterizedTest
    @CsvSource(
        "m/test_a.py,   '',                    '',                          false",
        "m/test_a.py,   m/pytest.ini,          '',                          true",
        "m/test_a.py,   m/setup.py,            '',                          true",
        "m/test_a.py,   setup.py,              '',                          false",
        "m/test_a.py,   m/.pytest.ini,         '',                          true",
        "m/test_a.py,   m/pytest.toml,         '',                          true",
        "m/test_a.py,   m/.pytest.toml,        '',                          true",
        "m/test_a.py,   m/pyproject.toml,      '[project]',                 true",
        "m/test_a.py,   m/tox.ini,             '[pytest]',                  true",
        "m/test_a.py,   m/tox.ini,             '[tox]',                     false",
        "m/test_a.py,   m/setup.cfg,           '[tool:pytest]',             true",
        "m/test_a.py,   m/setup.cfg,           '[metadata]',                false",
        "m/a/test_a.py, m/pytest.ini,          '',                          true",
        "m/test_a.py,   m/sub/pytest.ini,      '',                          false",
        "m/test_a.py,   pytest.ini,            '',                          false",
        "test_a.py,     pytest.ini,            '',                          false",
        "m/test_a.py,   ../pytest.ini,         '',                          false",
        "../o/test_a.py, ../o/pytest.ini,      '',                          false",
    )
    fun `a run without a config keeps out one that lies between a rerun's files and the rootdir`(
        test: String,
        config: String,
        text: String,
        inTheWay: Boolean,
    ) {
        val file = write(test)
        if (config.isNotEmpty()) write(config, text)

        val options = rerunSettings(RunSettings(null, root, root), listOf(write("test_first.py"), file))

        val forced = listOf("-c/dev/null", "--rootdir=$root", "--confcutdir=$root")
        assertEquals(if (inTheWay) forced else emptyList(), options)
    }

    @ParameterizedTest
    @CsvSource("''", "gone")
    fun `a confcutdir the first run did not have, or that is gone, is not passed`(confcutdir: String) {
        val file = write("m/test_a.py")
        write("m/pytest.ini")

        val settings = RunSettings(null, root, confcutdir.ifEmpty { null }?.let(root::resolve))
        val options = rerunSettings(settings, listOf(file))

        assertEquals(listOf("-c/dev/null", "--rootdir=$root"), options)
    }

    @ParameterizedTest
    @CsvSource("'\$HOME', true", "gone, false")
    fun `a rootdir that pytest would expand, or that is gone, gives nothing`(
        name: String,
        there: Boolean,
    ) {
        val rootdir = root.resolve(name)
        val inifile = write("pytest.ini")
        if (there) Files.createDirectories(rootdir)

        assertEquals(emptyList(), rerunSettings(RunSettings(inifile, rootdir, null), listOf(write("test_a.py"))))
    }

    @Test
    fun `a run that reported nothing gives nothing`() {
        assertEquals(emptyList(), rerunSettings(null, listOf(write("test_a.py"))))
    }
}
