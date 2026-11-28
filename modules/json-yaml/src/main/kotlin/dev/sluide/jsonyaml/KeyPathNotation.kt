package dev.sluide.jsonyaml

/** The text forms of a path; each returns null when the path has no such form (empty, or a non-string key). */
object KeyPathNotation {
    /** `.spec.containers[1]`; a key outside `[A-Za-z_][A-Za-z0-9_]*` is `."a.b"`. */
    fun jq(path: List<PathSegment>): String? =
        write(path) { out, segment ->
            when (segment) {
                is PathSegment.Index -> {
                    // in jq a bare [0] is an array literal, so a path starting with an index starts with a dot
                    if (out.isEmpty()) out.append('.')
                    out.append('[').append(segment.index).append(']')
                }

                is PathSegment.Key -> {
                    if (isShorthand(segment.name)) {
                        out.append('.').append(segment.name)
                    } else {
                        out.append('.')
                        quote(out, segment.name, '"')
                    }
                }
            }
        }

    /** RFC 9535: `$.spec.containers[1]`; a key outside the shorthand is `['a.b']`. */
    fun jsonPath(path: List<PathSegment>): String? =
        write(path, prefix = "$") { out, segment ->
            when (segment) {
                is PathSegment.Index -> {
                    out.append('[').append(segment.index).append(']')
                }

                is PathSegment.Key -> {
                    if (isShorthand(segment.name)) {
                        out.append('.').append(segment.name)
                    } else {
                        out.append('[')
                        quote(out, segment.name, '\'')
                        out.append(']')
                    }
                }
            }
        }

    /** RFC 6901: `/spec/containers/1`, `~` as `~0` and `/` as `~1`. */
    fun pointer(path: List<PathSegment>): String? =
        write(path) { out, segment ->
            when (segment) {
                is PathSegment.Index -> out.append('/').append(segment.index)
                is PathSegment.Key -> out.append('/').append(segment.name.replace("~", "~0").replace("/", "~1"))
            }
        }

    /**
     * Spring and Helm style: `spec.containers[1]`; a key with `.`, `[` or `]` is `[a.b]`. An empty key, a key that
     * starts or ends with whitespace, and a first key starting with `/` or `$` (which the query reader would take for
     * another notation), are bracketed too. Null for a key with `]` right before `.` or `[`: `[a].b]` and `[x][y]`
     * would read back as other paths.
     */
    fun dotted(path: List<PathSegment>): String? =
        if (path.any { it is PathSegment.Key && AMBIGUOUS_KEY.containsMatchIn(it.name) }) null else writeDotted(path)

    private fun writeDotted(path: List<PathSegment>): String? =
        write(path) { out, segment ->
            when (segment) {
                is PathSegment.Index -> {
                    out.append('[').append(segment.index).append(']')
                }

                is PathSegment.Key -> {
                    val name = segment.name
                    val bracketed =
                        BRACKETED_KEY.containsMatchIn(name) || (out.isEmpty() && name[0] in "/$")
                    when {
                        bracketed -> out.append('[').append(name).append(']')
                        out.isEmpty() -> out.append(name)
                        else -> out.append('.').append(name)
                    }
                }
            }
        }

    private inline fun write(
        path: List<PathSegment>,
        prefix: String = "",
        append: (StringBuilder, PathSegment) -> Unit,
    ): String? {
        if (path.isEmpty() || path.any { it is PathSegment.Key && !it.isString }) return null
        val out = StringBuilder(prefix)
        for (segment in path) append(out, segment)
        return out.toString()
    }

    private fun isShorthand(name: String) = SHORTHAND_NAME.matches(name)

    /** [name] as a string literal in [quote]s, with the quote, backslash and control characters escaped. */
    private fun quote(
        out: StringBuilder,
        name: String,
        quote: Char,
    ) {
        out.append(quote)
        for (c in name) {
            when {
                c == quote || c == '\\' -> out.append('\\').append(c)
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c == '\b' -> out.append("\\b")
                c == '\u000c' -> out.append("\\f")
                c < ' ' -> out.append("\\u").append("%04x".format(c.code))
                else -> out.append(c)
            }
        }
        out.append(quote)
    }
}

/** The names that jq and JSONPath write after a dot. */
internal val SHORTHAND_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")

/** A key that dotted notation writes as `[key]`: empty, with a dot or a bracket, or with whitespace at an end. */
private val BRACKETED_KEY = Regex("^$|[.\\[\\]]|^\\s|\\s\\z")

/** A key whose `]` the reader would take for the closing one. */
private val AMBIGUOUS_KEY = Regex("\\][.\\[]")
