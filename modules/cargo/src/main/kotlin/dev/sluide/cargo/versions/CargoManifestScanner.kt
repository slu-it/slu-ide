package dev.sluide.cargo.versions

/**
 * Finds the crates.io dependencies of a `Cargo.toml` and where their version requirements stand in the text.
 *
 * A small scanner of its own, not a TOML parser: it knows tables, keys, strings, comments, arrays and inline tables
 * just well enough to find `version` and `package` of the dependency tables. Entries with `path`, `git`, `registry`
 * or `workspace`, without a version or with an escape in the version are left out.
 */
object CargoManifestScanner {
    /** The dependencies in document order; malformed lines are skipped, nothing is thrown. */
    fun dependencies(text: String): List<CrateDependency> = Scan(text).run()
}

private val dependencyTables =
    setOf("dependencies", "dev-dependencies", "build-dependencies", "dev_dependencies", "build_dependencies")

private enum class Kind { OTHER, ENTRIES, ONE_ENTRY }

/** A string value: [start, end) is its text without quotes. */
private class Str(
    val start: Int,
    val end: Int,
    val next: Int,
    val usable: Boolean,
)

private class Key(
    val segments: List<String>,
    val next: Int,
)

private class Entry(
    val key: String,
) {
    var start = -1
    var end = -1
    var packageName: String? = null
    var skip = false
}

private class Scan(
    private val text: String,
) {
    private val found = mutableListOf<CrateDependency>()
    private var entries = LinkedHashMap<String, Entry>()
    private var kind = Kind.OTHER
    private var tableEntry = ""
    private var pos = 0

    /** The end of the value being read, from [skipValue]: what an inline table or array may read up to. */
    private var limit = 0

    fun run(): List<CrateDependency> {
        while (pos < text.length) {
            val c = text[pos]
            when {
                c == ' ' || c == '\t' || c == '\r' || c == '\n' -> pos++
                c == '#' -> pos = endOfLine(pos)
                c == '[' -> header()
                else -> keyValue()
            }
        }
        flush()
        return found
    }

    private fun flush() {
        entries.values.forEach { entry ->
            if (!entry.skip && entry.start >= 0) {
                val crate = entry.packageName?.takeIf { it.isNotBlank() } ?: entry.key
                val requirement = text.substring(entry.start, entry.end)
                found += CrateDependency(entry.key, crate, requirement, entry.start, entry.end)
            }
        }
        entries = LinkedHashMap()
    }

    private fun header() {
        flush()
        kind = Kind.OTHER
        val key = key(pos + 1)
        if (key != null) {
            val close = skipSpaces(key.next)
            if (close < text.length && text[close] == ']' && restIsEmpty(close + 1)) classify(key.segments)
        }
        pos = endOfLine(pos)
    }

    private fun restIsEmpty(from: Int): Boolean {
        val i = skipSpaces(from)
        return i >= text.length || text[i] == '\n' || text[i] == '\r' || text[i] == '#'
    }

    private fun classify(s: List<String>) {
        val target = s.firstOrNull() == "target"
        when {
            s.size == 1 && s[0] in dependencyTables -> kind = Kind.ENTRIES
            s.size == 2 && s[0] == "workspace" && s[1] == "dependencies" -> kind = Kind.ENTRIES
            s.size == 3 && target && s[2] in dependencyTables -> kind = Kind.ENTRIES
            s.size == 2 && s[0] in dependencyTables -> oneEntry(s[1])
            s.size == 3 && s[0] == "workspace" && s[1] == "dependencies" -> oneEntry(s[2])
            s.size == 4 && target && s[2] in dependencyTables -> oneEntry(s[3])
        }
    }

    private fun oneEntry(name: String) {
        kind = Kind.ONE_ENTRY
        tableEntry = name
    }

    private fun keyValue() {
        val key = key(pos)
        val eq = if (key == null) -1 else skipSpaces(key.next)
        if (key == null || eq >= text.length || text[eq] != '=') {
            pos = endOfLine(pos)
            return
        }
        val value = skipSpaces(eq + 1)
        limit = skipValue(value)
        val s = key.segments
        when (kind) {
            Kind.ENTRIES -> {
                when (s.size) {
                    1 -> wholeEntry(s[0], value)
                    2 -> field(entry(s[0]), s[1], value)
                }
            }

            Kind.ONE_ENTRY -> {
                if (s.size == 1) field(entry(tableEntry), s[0], value)
            }

            Kind.OTHER -> {}
        }
        pos = limit
    }

    private fun entry(name: String): Entry = entries.getOrPut(name) { Entry(name) }

    private fun wholeEntry(
        name: String,
        value: Int,
    ) {
        if (value >= text.length) return
        when (text[value]) {
            '"', '\'' -> field(entry(name), "version", value)
            '{' -> if (!inlineTable(entry(name), value)) entry(name).skip = true
        }
    }

    private fun field(
        entry: Entry,
        name: String,
        value: Int,
    ) {
        when (name) {
            "version" -> {
                setVersion(entry, value)
            }

            "package" -> {
                val str = string(value)
                if (str == null ||
                    !str.usable
                ) {
                    entry.skip = true
                } else {
                    entry.packageName = text.substring(str.start, str.end)
                }
            }

            "path", "git", "registry", "workspace" -> {
                entry.skip = true
            }
        }
    }

    private fun setVersion(
        entry: Entry,
        value: Int,
    ) {
        val str = string(value) ?: return
        if (str.usable && text.substring(str.start, str.end).isNotBlank()) {
            entry.start = str.start
            entry.end = str.end
        }
    }

    /** Reads `{ key = value, ... }` at [from] into [entry], over lines and comments; false when it is malformed. */
    private fun inlineTable(
        entry: Entry,
        from: Int,
    ): Boolean {
        var p = from + 1
        while (true) {
            p = skipTrivia(p)
            if (p >= limit) return false
            if (text[p] == '}') return true
            val key = key(p) ?: return false
            p = skipTrivia(key.next)
            if (p >= limit || text[p] != '=') return false
            p = skipTrivia(p + 1)
            if (key.segments.size == 1) field(entry, key.segments[0], p)
            p = skipTrivia(inlineValue(p) ?: return false)
            if (p < limit && text[p] == ',') {
                p++
            } else if (p >= limit || text[p] != '}') {
                return false
            }
        }
    }

    private fun skipTrivia(from: Int): Int {
        var i = from
        while (i < limit) {
            when (text[i]) {
                ' ', '\t', '\r', '\n' -> i++
                '#' -> i = endOfLine(i)
                else -> return i
            }
        }
        return i
    }

    private fun inlineValue(from: Int): Int? =
        when (text.getOrNull(from)) {
            '"', '\'' -> {
                string(from)?.next
            }

            '[', '{' -> {
                nested(from)
            }

            else -> {
                var p = from
                while (p < limit && text[p] !in ",} \t\r\n#") p++
                if (p == from) null else p
            }
        }

    /** The index after the bracket pair that opens at [from], over lines, strings and comments; null at the end. */
    private fun nested(from: Int): Int? {
        var depth = 0
        var i = from
        while (i < limit) {
            when (text[i]) {
                '[', '{' -> depth++
                ']', '}' -> if (--depth == 0) return i + 1
                '"', '\'' -> i = (string(i)?.next ?: endOfLine(i)) - 1
                '#' -> i = endOfLine(i) - 1
            }
            i++
        }
        return null
    }

    /**
     * The end of the value that starts at [from]: its line, or the line where its `[` and `{` are all closed. An
     * unclosed bracket swallows the rest of the text; a string that does not close ends at its line.
     */
    private fun skipValue(from: Int): Int {
        var depth = 0
        var i = from
        while (i < text.length) {
            when (text[i]) {
                '[', '{' -> depth++
                ']', '}' -> if (depth > 0) depth--
                '"', '\'' -> i = (string(i)?.next ?: endOfLine(i)) - 1
                '#' -> i = endOfLine(i) - 1
                '\n' -> if (depth == 0) return i
            }
            i++
        }
        return text.length
    }

    private fun string(from: Int): Str? {
        if (from >= text.length || (text[from] != '"' && text[from] != '\'')) return null
        val quote = text[from]
        val triple = "$quote$quote$quote"
        if (text.startsWith(triple, from)) {
            val close = text.indexOf(triple, from + 3)
            return Str(from, from, if (close < 0) text.length else close + 3, false)
        }
        var i = from + 1
        var escaped = false
        while (i < text.length && text[i] != '\n') {
            if (text[i] == quote) return Str(from + 1, i, i + 1, !escaped)
            if (quote == '"' && text[i] == '\\') {
                escaped = true
                if (i + 1 < text.length && text[i + 1] != '\n') i++
            }
            i++
        }
        return null
    }

    private fun key(from: Int): Key? {
        val segments = mutableListOf<String>()
        var i = skipSpaces(from)
        while (true) {
            if (i >= text.length) return null
            if (text[i] == '"' || text[i] == '\'') {
                val str = string(i)
                if (str == null || !str.usable) return null
                segments += text.substring(str.start, str.end)
                i = str.next
            } else {
                val start = i
                while (i < text.length && (text[i].isLetterOrDigit() || text[i] == '_' || text[i] == '-')) i++
                if (i == start) return null
                segments += text.substring(start, i)
            }
            i = skipSpaces(i)
            if (i < text.length && text[i] == '.') i = skipSpaces(i + 1) else return Key(segments, i)
        }
    }

    private fun skipSpaces(from: Int): Int {
        var i = from
        while (i < text.length && (text[i] == ' ' || text[i] == '\t')) i++
        return i
    }

    private fun endOfLine(from: Int): Int {
        val i = text.indexOf('\n', from)
        return if (i < 0) text.length else i
    }
}
