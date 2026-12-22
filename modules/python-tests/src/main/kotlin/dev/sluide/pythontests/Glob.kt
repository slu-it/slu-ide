package dev.sluide.pythontests

/**
 * A glob as Python's `fnmatch` reads it, without the case folding of Windows: `*` is any run of characters (also `/`),
 * `?` one character, `[ab]`, `[a-z]` and `[!a]` one in or out of the class, a `[` that no `]` closes is itself.
 * Matching takes at most text length times pattern length steps (no backtracking beyond the last `*`), so a pattern
 * of a hostile project cannot stall a menu.
 */
internal class Glob(
    pattern: String,
) {
    /** One character of the text each; `null` is a `*`. */
    private val atoms: List<((Int) -> Boolean)?> = parse(pattern.codePoints().toArray())

    fun matches(text: String): Boolean {
        val chars = text.codePoints().toArray()
        var t = 0
        var p = 0
        var star = -1
        var resume = 0
        while (t < chars.size) {
            val atom = atoms.getOrNull(p)
            when {
                p < atoms.size && atom == null -> {
                    star = p++
                    resume = t
                }

                atom != null && atom(chars[t]) -> {
                    p++
                    t++
                }

                star >= 0 -> {
                    p = star + 1
                    t = ++resume
                }

                else -> {
                    return false
                }
            }
        }
        while (p < atoms.size && atoms[p] == null) p++
        return p == atoms.size
    }

    private fun parse(pattern: IntArray): List<((Int) -> Boolean)?> {
        val result = mutableListOf<((Int) -> Boolean)?>()
        var i = 0
        while (i < pattern.size) {
            val c = pattern[i]
            val end = if (c == '['.code) classEnd(pattern, i) else null
            when {
                c == '*'.code -> {
                    result.add(null)
                }

                c == '?'.code -> {
                    result.add { true }
                }

                end != null -> {
                    result.add(characterClass(pattern.copyOfRange(i + 1, end)))
                    i = end
                }

                else -> {
                    result.add { it == c }
                }
            }
            i++
        }
        return result
    }

    /** The index of the `]` that closes the class opened at [open]; what follows `[` or `[!` is in it, a `]` too. */
    private fun classEnd(
        pattern: IntArray,
        open: Int,
    ): Int? {
        val negated = open + 1 < pattern.size && pattern[open + 1] == '!'.code
        val first = if (negated) open + 2 else open + 1
        return (first + 1 until pattern.size).firstOrNull { pattern[it] == ']'.code }
    }

    private fun characterClass(body: IntArray): (Int) -> Boolean {
        val negated = body.first() == '!'.code
        val ranges = mutableListOf<IntRange>()
        var i = if (negated) 1 else 0
        while (i < body.size) {
            if (i + 2 < body.size && body[i + 1] == '-'.code) {
                ranges.add(body[i]..body[i + 2])
                i += 3
            } else {
                ranges.add(body[i]..body[i])
                i++
            }
        }
        return { char -> ranges.any { char in it } != negated }
    }
}
