package dev.sluide.jsonschema.match

/**
 * One file-match pattern of the SchemaStore catalog, matched against a whole path (ADR 0200). The syntax is the
 * common glob subset the catalog uses, written for this matcher, not a copy of another tool's rules:
 * - `*` any characters but `/`, `?` one such character, `[a-c]` and `[!a]` (or `[^a]`) a character,
 * - `**` any characters including `/`, `**` + `/` any number of folders (also none),
 * - `{a,b}` alternatives (up to [MAX_EXPANSIONS] spellings), `!(a|b)` anything but the alternatives,
 * - everything else, also an unclosed `[`, `{` or `!(`, is literal; matching is case sensitive.
 *
 * A pattern matches from the start of the path or right after a `/` and must reach the end of the path, so
 * `package.json` matches at any depth; a leading `/` makes it match from the start of the path only. The matcher
 * works on the pattern's tokens with a memo (steps up to tokens times path length), so no pattern or path can make it
 * take exponential time; a path over [MAX_PATH] characters matches nothing. A `!` in front of a whole pattern is
 * [GlobSet]'s business.
 */
internal class Glob(
    val pattern: String,
) {
    private val anchored = pattern.startsWith("/")
    private val spellings: List<List<Token>> = expand(pattern)?.map(::tokens).orEmpty()

    // The literal characters each spelling ends with: a path without them cannot match, which spares the memo for
    // most of the catalog's patterns.
    private val tails: List<String> =
        spellings.map { spelling ->
            spelling.takeLastWhile { it is Token.Lit }.joinToString("") { (it as Token.Lit).char.toString() }
        }

    /** Whether [path] (any separators, absolute or relative) matches. */
    fun matches(path: String): Boolean {
        if (path.length > MAX_PATH) return false
        val text = path.replace('\\', '/')
        val starts = if (anchored) listOf(0) else listOf(0) + text.indices.filter { text[it] == '/' }.map { it + 1 }
        return spellings.indices.any { text.endsWith(tails[it]) && Run(spellings[it], text).matchesAt(starts) }
    }

    private sealed interface Token {
        data class Lit(
            val char: Char,
        ) : Token

        data object One : Token

        data object Star : Token

        data object GlobStar : Token

        data object FolderStar : Token

        data class Cls(
            val ranges: List<CharRange>,
            val negated: Boolean,
        ) : Token {
            fun accepts(char: Char) = ranges.any { char in it } != negated
        }

        data class Not(
            val alternatives: List<List<Token>>,
        ) : Token
    }

    private class Run(
        private val tokens: List<Token>,
        private val text: String,
    ) {
        private val width = text.length + 1
        private val memo = ByteArray((tokens.size + 1) * width)

        fun matchesAt(starts: List<Int>): Boolean = starts.any { go(0, it) }

        private fun go(
            index: Int,
            pos: Int,
        ): Boolean {
            if (index == tokens.size) return pos == text.length
            val key = index * width + pos
            if (memo[key] != UNKNOWN) return memo[key] == TRUE
            val result = step(tokens[index], index, pos)
            memo[key] = if (result) TRUE else FALSE
            return result
        }

        private fun step(
            token: Token,
            index: Int,
            pos: Int,
        ): Boolean {
            val inText = pos < text.length
            return when (token) {
                is Token.Lit -> {
                    inText && text[pos] == token.char && go(index + 1, pos + 1)
                }

                Token.One -> {
                    inText && text[pos] != '/' && go(index + 1, pos + 1)
                }

                is Token.Cls -> {
                    inText && text[pos] != '/' && token.accepts(text[pos]) && go(index + 1, pos + 1)
                }

                Token.Star -> {
                    (pos..segmentEnd(pos)).any { go(index + 1, it) }
                }

                Token.GlobStar -> {
                    (pos..text.length).any { go(index + 1, it) }
                }

                Token.FolderStar -> {
                    go(index + 1, pos) || (pos until text.length).any { text[it] == '/' && go(index + 1, it + 1) }
                }

                is Token.Not -> {
                    (pos..segmentEnd(pos)).any { end ->
                        token.alternatives.none { Run(it, text.substring(pos, end)).matchesAt(listOf(0)) } &&
                            go(index + 1, end)
                    }
                }
            }
        }

        private fun segmentEnd(pos: Int): Int {
            val slash = text.indexOf('/', pos)
            return if (slash < 0) text.length else slash
        }
    }

    companion object {
        const val MAX_PATH = 4096
        const val MAX_EXPANSIONS = 64
        private const val UNKNOWN: Byte = 0
        private const val TRUE: Byte = 1
        private const val FALSE: Byte = 2

        /** The pattern with its `{a,b}` groups spelled out; null when that would be more than [MAX_EXPANSIONS]. */
        private fun expand(pattern: String): List<String>? {
            val open = pattern.indexOf('{')
            val close = if (open == -1) -1 else closing(pattern, open, '{', '}')
            val parts = if (close == -1) emptyList() else splitTop(pattern.substring(open + 1, close), ',')
            if (parts.size < 2) {
                // No group, an unclosed one, or one without a comma: the text up to the brace is plain.
                return if (open == -1) {
                    listOf(pattern)
                } else {
                    expand(pattern.substring(open + 1))?.map { pattern.substring(0, open + 1) + it }
                }
            }
            val head = pattern.substring(0, open)
            val tails = expand(pattern.substring(close + 1)) ?: return null
            val results =
                parts.flatMap { part -> expand(part) ?: return null }.flatMap { alt -> tails.map { head + alt + it } }
            return results.takeIf { it.size <= MAX_EXPANSIONS }
        }

        /** The index of the bracket that closes the one at [open], or -1. */
        private fun closing(
            text: String,
            open: Int,
            opening: Char,
            closing: Char,
        ): Int {
            var depth = 0
            for (i in open until text.length) {
                if (text[i] == opening) depth++
                if (text[i] == closing && --depth == 0) return i
            }
            return -1
        }

        private fun splitTop(
            text: String,
            separator: Char,
        ): List<String> {
            val parts = mutableListOf<String>()
            var depth = 0
            var from = 0
            for (i in text.indices) {
                when (text[i]) {
                    '{', '(' -> depth++
                    '}', ')' -> depth--
                    separator -> if (depth == 0) parts += text.substring(from, i).also { from = i + 1 }
                }
            }
            return parts + text.substring(from)
        }

        private fun tokens(spelling: String): List<Token> {
            val out = mutableListOf<Token>()
            var i = 0
            while (i < spelling.length) {
                val c = spelling[i]
                i +=
                    when {
                        c == '*' -> star(spelling, i, out)
                        c == '?' -> 1.also { out += Token.One }
                        c == '[' -> bracket(spelling, i, out)
                        c == '!' && spelling.startsWith("(", i + 1) -> negated(spelling, i, out)
                        else -> 1.also { out += Token.Lit(c) }
                    }
            }
            return out
        }

        private fun star(
            spelling: String,
            at: Int,
            out: MutableList<Token>,
        ): Int {
            var end = at
            while (end < spelling.length && spelling[end] == '*') end++
            when {
                end - at == 1 -> out += Token.Star
                spelling.startsWith("/", end) -> out += Token.FolderStar
                else -> out += Token.GlobStar
            }
            return if (end - at > 1 && spelling.startsWith("/", end)) end - at + 1 else end - at
        }

        private fun bracket(
            spelling: String,
            at: Int,
            out: MutableList<Token>,
        ): Int {
            val negated = spelling.startsWith("!", at + 1) || spelling.startsWith("^", at + 1)
            val first = at + if (negated) 2 else 1
            val close = spelling.indexOf(']', first + 1)
            if (close == -1) {
                out += Token.Lit('[')
                return 1
            }
            val ranges = mutableListOf<CharRange>()
            var i = first
            while (i < close) {
                if (i + 2 < close && spelling[i + 1] == '-') {
                    ranges += spelling[i]..spelling[i + 2]
                    i += 3
                } else {
                    ranges += spelling[i]..spelling[i]
                    i++
                }
            }
            out += Token.Cls(ranges, negated)
            return close + 1 - at
        }

        private fun negated(
            spelling: String,
            at: Int,
            out: MutableList<Token>,
        ): Int {
            val close = closing(spelling, at + 1, '(', ')')
            if (close == -1) {
                out += Token.Lit('!')
                return 1
            }
            out += Token.Not(splitTop(spelling.substring(at + 2, close), '|').map(::tokens))
            return close + 1 - at
        }
    }
}

/** The `fileMatch` list of one catalog entry: matches when a pattern matches and no `!` pattern does. */
internal class GlobSet(
    patterns: List<String>,
) {
    private val negations = patterns.filter(::isNegation).map { Glob(it.substring(1)) }
    private val positives = patterns.filterNot(::isNegation).map(::Glob)

    fun matches(path: String): Boolean = positives.any { it.matches(path) } && negations.none { it.matches(path) }

    // `!(` starts an extglob, not a negation.
    private fun isNegation(pattern: String) = pattern.startsWith("!") && !pattern.startsWith("!(")
}
