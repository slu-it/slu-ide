package dev.sluide.pythontests

// The ini format as `iniconfig`, pytest's parser, reads it, and the way pytest splits a value.

private const val COMMENT_CHARS = "#;"

private class Ini {
    val sections = LinkedHashMap<String, LinkedHashMap<String, StringBuilder>>()
    private var section: LinkedHashMap<String, StringBuilder>? = null

    /** The value that an indented line continues. */
    private var value: StringBuilder? = null

    fun open(name: String) {
        if (name.isEmpty() || name in sections) throw BrokenConfig()
        section = LinkedHashMap<String, StringBuilder>().also { sections[name] = it }
        value = null
    }

    fun set(
        key: String,
        first: String,
    ) {
        // A value before the first section header fails here.
        val section = section!!
        if (key in section) throw BrokenConfig()
        value = StringBuilder(first).also { section[key] = it }
    }

    fun append(line: String) {
        // A continuation without a value to continue fails here.
        value!!.append('\n').append(line)
    }
}

/** The sections of [text] with their values, the lines of a continued one joined by `\n`. */
internal fun parseIni(text: String): Map<String, Map<String, String>> {
    val ini = Ini()
    text.lineSequence().forEach { ini.read(it.trimEnd()) }
    return ini.sections.mapValues { section -> section.value.mapValues { it.value.toString() } }
}

private fun Ini.read(line: String) {
    val content = line.trimStart()
    if (content.isEmpty() || content.first() in COMMENT_CHARS) return
    if (line.first() == '[') {
        // A comment may follow the header; a `[` line without the closing bracket continues a value.
        val header = line.takeWhile { it !in COMMENT_CHARS }.trimEnd()
        if (header.endsWith(']')) return open(header.substring(1, header.length - 1))
        return append(content)
    }
    if (line.first().isWhitespace()) return append(content)
    var separator = line.indexOf('=')
    // `key: a=b` is split at the colon.
    if (separator < 0 || ':' in line.substring(0, separator)) separator = line.indexOf(':')
    // A line with neither fails here.
    set(line.substring(0, separator).trim(), line.substring(separator + 1).trim())
}

/** Python's `shlex.split`: words at blanks, `'…'` and `"…"` quoting, `\` escaping. */
internal fun shellSplit(value: String): List<String> = ShellSplitter(value).split()

private class ShellSplitter(
    private val value: String,
) {
    private val words = mutableListOf<String>()
    private val word = StringBuilder()

    /** A quoted empty string is a word, a gap is not. */
    private var started = false
    private var at = 0

    fun split(): List<String> {
        while (at < value.length) {
            when (val c = value[at++]) {
                ' ', '\t', '\r', '\n' -> {
                    end()
                }

                '\\' -> {
                    add(next())
                }

                '\'', '"' -> {
                    quoted(c)
                }

                else -> {
                    add(c)
                }
            }
        }
        end()
        return words
    }

    /** Fails at the end of the value: an unclosed quote, a `\` with nothing to escape. */
    private fun next(): Char = value[at++]

    private fun add(c: Char) {
        word.append(c)
        started = true
    }

    private fun end() {
        if (started) words.add(word.toString())
        word.clear()
        started = false
    }

    private fun quoted(quote: Char) {
        started = true
        while (true) {
            var c = next()
            if (c == quote) return
            // Inside double quotes a backslash escapes only a double quote and itself.
            if (c == '\\' && quote == '"') {
                val escaped = next()
                if (escaped != '"' && escaped != '\\') add(c)
                c = escaped
            }
            add(c)
        }
    }
}
