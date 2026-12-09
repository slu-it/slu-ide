package dev.sluide.editors.asciidoc.engine

/**
 * The part of an included text that an `include::` directive's `lines` or `tag`/`tags` attribute selects, as
 * Asciidoctor 2.0.26 selects it (`Reader#preprocess_include_directive`): our include processor handles every include,
 * so Asciidoctor's own selection never runs. `lines` wins over the tags; without either the whole text is kept, tag
 * directives included.
 */
internal object IncludeSelection {
    /** The selected text, and the tags that were asked for but not found in the text. */
    data class Selected(
        val text: String,
        val missingTags: List<String>,
    )

    fun select(
        text: String,
        attributes: Map<String, Any?>,
    ): Selected {
        if ("lines" in attributes) return Selected(byLines(text, attributes["lines"].toString()), emptyList())
        val tags = tagSelection(attributes) ?: return Selected(text, emptyList())
        return byTags(text, tags)
    }

    /**
     * `lines=1..5;7;10..-1`: ranges and single lines, split by `,` when there is one, else by `;`; `-1` or an empty
     * end runs to the last line. Asciidoctor walks the sorted numbers once against the lines, so a number below the
     * first line (0) holds up the selection for good, and an open range takes every line after the highest number. The
     * ranges stay ranges: a document can name any number.
     */
    private fun byLines(
        text: String,
        spec: String,
    ): String {
        val ranges = mutableListOf<LongRange>()
        var open = false
        for (part in splitDelimited(spec)) {
            if (".." !in part) {
                ranges += rubyInt(part).let { it..it }
                continue
            }
            val from = rubyInt(part.substringBefore(".."))
            val end = part.substringAfter("..")
            if (end.isEmpty() || rubyInt(end) < 0) {
                ranges += from..from
                open = true
            } else {
                ranges += from..rubyInt(end)
            }
        }
        val numbers = ranges.filterNot(LongRange::isEmpty)
        if (numbers.isEmpty()) return text
        if (numbers.minOf { it.first } < 1) return ""
        val highest = numbers.maxOf { it.last }
        // One walk over the lines and the ranges sorted by their start: a range that ends before a line ends before
        // every later line too, and a later range starts no earlier than the current one.
        val sorted = numbers.sortedBy { it.first }
        var next = 0
        return text
            .split('\n')
            .filterIndexed { index, _ ->
                val line = index + 1L
                while (next < sorted.size && sorted[next].last < line) next++
                (next < sorted.size && line >= sorted[next].first) || (open && line > highest)
            }.joinToString("\n")
    }

    /** Tag name → select (true) or leave out (`!name`, false), in the order given; null when none is asked for. */
    private fun tagSelection(attributes: Map<String, Any?>): LinkedHashMap<String, Boolean>? {
        val names =
            when {
                "tag" in attributes -> listOf(attributes["tag"].toString())
                "tags" in attributes -> splitDelimited(attributes["tags"].toString())
                else -> return null
            }
        val tags = LinkedHashMap<String, Boolean>()
        for (name in names) {
            if (name.isEmpty() || name == "!") continue
            if (name.startsWith('!')) tags[name.substring(1)] = false else tags[name] = true
        }
        return tags.takeIf { it.isNotEmpty() }
    }

    private fun byTags(
        text: String,
        tags: LinkedHashMap<String, Boolean>,
    ): Selected {
        val baseSelect: Boolean
        val wildcard: Boolean?
        if ("**" in tags) {
            baseSelect = tags.remove("**") == true
            wildcard =
                when {
                    "*" in tags -> tags.remove("*")
                    !baseSelect && tags.values.firstOrNull() == false -> true
                    else -> null
                }
        } else if ("*" in tags) {
            if (tags.keys.first() == "*") {
                wildcard = tags.remove("*")
                baseSelect = wildcard == false
            } else {
                wildcard = tags.remove("*")
                baseSelect = false
            }
        } else {
            wildcard = null
            baseSelect = true !in tags.values
        }
        var select = baseSelect
        var activeTag: String? = null
        val stack = ArrayDeque<Pair<String, Boolean>>()
        val found = mutableSetOf<String>()
        val kept = mutableListOf<String>()
        for (line in text.split('\n')) {
            val directive = TAG_DIRECTIVE.find(line)
            if (directive == null) {
                if (select) kept += line
                continue
            }
            val name = directive.groupValues[2]
            if (directive.groupValues[1].isNotEmpty()) {
                if (name == activeTag) {
                    stack.removeLast()
                    activeTag = stack.lastOrNull()?.first
                    select = stack.lastOrNull()?.second ?: baseSelect
                } else if (name in tags) {
                    // A mismatched end tag closes its open tag without changing the selection.
                    stack.indexOfLast { it.first == name }.takeIf { it >= 0 }?.let(stack::removeAt)
                }
            } else if (name in tags) {
                select = tags.getValue(name)
                // Asciidoctor notes only selected tags; an excluded one is never asked for as missing.
                found += name
                activeTag = name
                stack.addLast(name to select)
            } else if (wildcard != null) {
                select = if (activeTag != null && !select) false else wildcard
                activeTag = name
                stack.addLast(name to select)
            }
        }
        return Selected(kept.joinToString("\n"), tags.filterValues { it }.keys.filter { it !in found })
    }

    /** Asciidoctor's `split_delimited_value` on Ruby's `split`: by `,` when there is one, else by `;`. */
    private fun splitDelimited(value: String): List<String> =
        value.split(if (',' in value) ',' else ';').dropLastWhile(String::isEmpty)

    /**
     * Ruby's `String#to_i`: leading blanks, an optional sign and the digits after it; 0 without digits. A number
     * beyond a Long, which Ruby keeps, becomes the Long's bound: no file has that many lines.
     */
    private fun rubyInt(value: String): Long {
        val digits = (RUBY_INT.find(value) ?: return 0).groupValues[1]
        return digits.toLongOrNull() ?: if (digits.startsWith('-')) Long.MIN_VALUE else Long.MAX_VALUE
    }

    // Asciidoctor's TagDirectiveRx: `tag::name[]` or `end::name[]`, then the line's end or a blank.
    private val TAG_DIRECTIVE = Regex("""\b(?:tag|(e)nd)::(\S+?)\[](?=$|[ \r])""")
    private val RUBY_INT = Regex("""^\s*([-+]?\d+)""")
}
