package dev.sluide.pythontests

import tools.jackson.databind.JsonNode
import tools.jackson.dataformat.toml.TomlMapper
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

// What one config file says, as `_pytest/config/findpaths.py` of pytest 9 reads it.

/** A project names a handful of patterns; more would cost time. */
private const val MAX_PATTERNS = 100

/** `python_files` may list whole paths, and is matched once for a file. */
private const val MAX_FILE_PATTERN_LENGTH = 1_000

/** The characters of the class or function patterns together: they are matched against every name of a file. */
private const val MAX_NAME_PATTERNS_LENGTH = 500

private const val FILES = "python_files"
private const val CLASSES = "python_classes"
private const val FUNCTIONS = "python_functions"

private val toml = TomlMapper()

/** pytest would refuse to run with this file. */
internal class BrokenConfig : RuntimeException()

/**
 * The names the config file [name] with [bytes] sets; null if it holds nothing for pytest, so the search goes on;
 * [PytestNames.DEFAULTS] if it is broken.
 */
internal fun parseConfig(
    name: String,
    bytes: ByteArray,
): PytestNames? =
    try {
        val text =
            Charsets.UTF_8
                .newDecoder()
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        when {
            name.endsWith("pytest.toml") -> pytestToml(text)
            name == "pyproject.toml" -> pyprojectToml(text)
            else -> ini(name, parseIni(text.removePrefix("\uFEFF")))
        }
    } catch (_: CharacterCodingException) {
        PytestNames.DEFAULTS
    } catch (_: RuntimeException) {
        // BrokenConfig, a JacksonException, or what Jackson's TOML parser and nodes throw on some documents and values.
        PytestNames.DEFAULTS
    }

/** `pytest.ini` always counts; `tox.ini` and `setup.cfg` with their section only. */
private fun ini(
    name: String,
    sections: Map<String, Map<String, String>>,
): PytestNames? {
    val section =
        when (name) {
            "setup.cfg" -> {
                sections["tool:pytest"]
                    ?: if ("pytest" in sections) throw BrokenConfig() else null
            }

            "tox.ini" -> {
                sections["pytest"]
            }

            else -> {
                sections["pytest"].orEmpty()
            }
        }
    return section?.let { values -> namesOf { key -> values[key]?.let(::shellSplit) } }
}

/** Always counts; its `[pytest]` table holds native TOML values. Without one it sets nothing. */
private fun pytestToml(text: String): PytestNames {
    // Empty, or with options outside the table, an error to pytest: both give the defaults.
    return nativeNames(toml.readTree(text).path("pytest").asTable())
}

private fun JsonNode.asTable(): JsonNode = if (isObject) this else throw BrokenConfig()

private fun pyprojectToml(text: String): PytestNames? {
    // A byte order mark is an error to this parser, as to pytest's.
    val tool = toml.readTree(text).path("tool")
    if (tool.isMissingNode) return null
    val pytest = tool.asTable().path("pytest")
    if (pytest.isMissingNode) return null
    pytest.asTable()
    val iniOptions = pytest.get("ini_options")?.asTable()
    val native = pytest.properties().any { it.key != "ini_options" }
    if (native) {
        if (iniOptions != null && !iniOptions.isEmpty) throw BrokenConfig()
        return nativeNames(pytest)
    }
    if (iniOptions == null) return null
    return namesOf { key -> iniOptions.get(key)?.let(::iniValue) }
}

/** `[tool.pytest]` and `pytest.toml`: the value must be a list of strings. */
private fun nativeNames(table: JsonNode) = namesOf { key -> table.get(key)?.let(::strings) }

/** `[tool.pytest.ini_options]`: a list stays, a string is split like an ini value, another scalar becomes a string. */
private fun iniValue(value: JsonNode): List<String> =
    when {
        value.isArray -> strings(value)

        value.isString -> shellSplit(value.stringValue())

        // Python's spelling of a boolean. A table has no string form and fails.
        else -> listOf(value.asString().replaceFirstChar { it.uppercase() })
    }

private fun strings(value: JsonNode): List<String> {
    if (!value.isArray) throw BrokenConfig()
    // stringValue fails for anything but a string.
    return value.values().map { it.stringValue() }
}

/** The three settings from [value]; one the config leaves out keeps its default. */
private fun namesOf(value: (String) -> List<String>?): PytestNames {
    fun patterns(
        key: String,
        default: List<String>,
        tooLong: (List<String>) -> Boolean,
    ): List<String> {
        val patterns = value(key) ?: return default
        if (patterns.size > MAX_PATTERNS || tooLong(patterns)) throw BrokenConfig()
        return patterns
    }
    val longFile = { patterns: List<String> -> patterns.any { it.length > MAX_FILE_PATTERN_LENGTH } }
    val longNames = { patterns: List<String> -> patterns.sumOf { it.length } > MAX_NAME_PATTERNS_LENGTH }
    return PytestNames(
        patterns(FILES, PytestNames.DEFAULTS.files, longFile),
        patterns(CLASSES, PytestNames.DEFAULTS.classes, longNames),
        patterns(FUNCTIONS, PytestNames.DEFAULTS.functions, longNames),
    )
}
