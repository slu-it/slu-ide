package dev.sluide.pythontests

// Just enough of Python's lexical rules to tell code from strings and comments, and one statement from the next.

/**
 * A word, an operator or a string. The [text] of a string is a `"` and its content, so that no string reads as a word
 * or an operator.
 */
internal class Token(
    val text: String,
    val line: Int,
) {
    val isName get() = Character.isUnicodeIdentifierStart(text.codePointAt(0)) || text[0] == '_'
}

/** A line as Python sees it: joined by backslashes and brackets. [indent] is its column, tabs counted as Python does. */
internal class LogicalLine(
    val indent: Int,
    val tokens: List<Token>,
    /** The last line that holds code of it. */
    val lastLine: Int,
)

/** More of a statement is not kept: only the headers of classes and functions are read. */
private const val MAX_TOKENS = 10_000

private const val TAB_WIDTH = 8

/** F-strings nested deeper are read as plain strings; far beyond what anyone writes, and the stack stays flat. */
private const val MAX_NESTED_STRINGS = 20

private const val MAX_PREFIX_LENGTH = 2

private val STRING_PREFIXES = setOf("r", "u", "f", "t", "b", "br", "rb", "fr", "rf", "tr", "rt")

private val TWO_CHAR_STARTS = "=!<>:+-*/%&|^@"

/** Reads [text] once, one logical line after the other; never fails, whatever the text is. */
internal class PythonLexer(
    private val text: String,
) {
    private var at = if (text.startsWith('\uFEFF')) 1 else 0
    private var line = 0
    private var depth = 0
    private var tokens = mutableListOf<Token>()
    private var lastLine = 0

    /** The next logical line with code; null at the end of the text. */
    fun next(): LogicalLine? {
        while (at < text.length) {
            val indent = indent()
            tokens = mutableListOf()
            statement()
            if (tokens.isNotEmpty()) return LogicalLine(indent, tokens, lastLine)
        }
        return null
    }

    private fun indent(): Int {
        var column = 0
        while (at < text.length) {
            column =
                when (text[at]) {
                    ' ' -> column + 1
                    '\t' -> (column / TAB_WIDTH + 1) * TAB_WIDTH
                    '\u000c' -> 0
                    else -> return column
                }
            at++
        }
        return column
    }

    /** The tokens up to and with the line break that ends the logical line. */
    private fun statement() {
        while (at < text.length) {
            when (val c = text[at]) {
                '\n', '\r' -> {
                    lineBreak()
                    // A def or class stands in no bracket, so one is unclosed: most often it is being typed.
                    if (startsDefinition(at)) depth = 0
                    if (depth == 0) return
                }

                '#' -> {
                    skipComment()
                }

                '\\' -> {
                    at++
                    if (atLineBreak()) lineBreak()
                }

                ' ', '\t', '\u000c' -> {
                    at++
                }

                '"', '\'' -> {
                    string(prefix = "")
                }

                '(', '[', '{' -> {
                    depth++
                    operator(1)
                }

                ')', ']', '}' -> {
                    if (depth > 0) depth--
                    operator(1)
                }

                else -> {
                    if (isWordPart(text.codePointAt(at))) {
                        word()
                    } else {
                        operator(if (c in TWO_CHAR_STARTS && text.startsWith("=", at + 1)) 2 else 1)
                    }
                }
            }
        }
    }

    /** Whether the line that starts at [from] starts with `def`, `async def` or `class`. */
    private fun startsDefinition(from: Int): Boolean {
        val start = skipBlanks(from)
        if (startsWord("def", start) || startsWord("class", start)) return true
        return startsWord("async", start) && startsWord("def", skipBlanks(start + "async".length))
    }

    private fun skipBlanks(from: Int): Int {
        var end = from
        while (end < text.length && text[end] in " \t\u000c") end++
        return end
    }

    private fun startsWord(
        word: String,
        from: Int,
    ): Boolean {
        if (!text.startsWith(word, from)) return false
        val end = from + word.length
        return end == text.length || !isWordPart(text.codePointAt(end))
    }

    private fun atLineBreak() = at < text.length && (text[at] == '\n' || text[at] == '\r')

    private fun lineBreak() {
        if (text.startsWith("\r\n", at)) at++
        at++
        line++
    }

    private fun skipComment() {
        while (at < text.length && text[at] != '\n' && text[at] != '\r') at++
    }

    private fun add(token: Token) {
        if (tokens.size < MAX_TOKENS) tokens.add(token)
        lastLine = line
    }

    private fun operator(length: Int) {
        add(Token(text.substring(at, at + length), line))
        at += length
    }

    private fun isWordPart(codePoint: Int) = Character.isUnicodeIdentifierPart(codePoint)

    private fun word() {
        val start = at
        while (at < text.length) {
            val codePoint = text.codePointAt(at)
            if (!isWordPart(codePoint)) break
            at += Character.charCount(codePoint)
        }
        val word = text.substring(start, at)
        val quoteFollows = at < text.length && (text[at] == '"' || text[at] == '\'')
        if (quoteFollows && word.lowercase() in STRING_PREFIXES) {
            string(word.lowercase())
        } else {
            add(Token(word, line))
        }
    }

    private fun string(prefix: String) {
        val startLine = line
        val start = at + openingQuotes().length
        val end = skipString(prefix, depth = 0)
        add(Token("\"" + text.substring(start, end), startLine))
    }

    /**
     * Skips the string whose opening quote is at the current position, and returns where its content ends. An
     * unclosed single-quoted string ends with its line, an unclosed triple-quoted one with the text. [prefix] is its
     * lower-case prefix, [depth] the number of f-strings around it.
     */
    private fun skipString(
        prefix: String,
        depth: Int,
    ): Int {
        val closing = openingQuotes()
        val triple = closing.length > 1
        val formatted = depth < MAX_NESTED_STRINGS && ('f' in prefix || 't' in prefix)
        at += closing.length
        while (at < text.length) {
            val c = text[at]
            when {
                text.startsWith(closing, at) -> {
                    at += closing.length
                    return at - closing.length
                }

                c == '\\' -> {
                    escape()
                }

                atLineBreak() -> {
                    if (!triple) return at
                    lineBreak()
                }

                formatted && c == '{' -> {
                    at++
                    if (text.startsWith("{", at)) at++ else skipExpression(depth)
                }

                else -> {
                    at++
                }
            }
        }
        return at
    }

    /** The quote or the three quotes of the string that starts at the current position. */
    private fun openingQuotes(): String {
        val three = "${text[at]}".repeat(3)
        return if (text.startsWith(three, at)) three else three.take(1)
    }

    /** Skips a backslash in a string and what it escapes, as CPython's tokenizer reads it. */
    private fun escape() {
        at++
        when {
            atLineBreak() -> lineBreak()

            // In an f-string a backslash escapes no brace: `\{{` is a backslash and an escaped brace. In another
            // string it makes no difference.
            text.startsWith("{", at) -> return

            else -> at = minOf(at + 1, text.length)
        }
    }

    /**
     * Skips the expression of an f-string's `{…}`, which may hold the string's own quotes and line breaks (Python
     * 3.12), up to behind its `}` or the `:` of its format, which is text of the string again. An unclosed one ends
     * before a line that starts a definition, or with the text.
     */
    private fun skipExpression(depth: Int) {
        var open = 0
        while (at < text.length) {
            val c = text[at]
            when {
                c == '"' || c == '\'' -> {
                    skipString(prefixBefore(at), depth + 1)
                }

                c == '#' -> {
                    skipComment()
                }

                atLineBreak() -> {
                    // The string ends here, before the definition, so the statement can end too.
                    val next = at + if (text.startsWith("\r\n", at)) 2 else 1
                    if (startsDefinition(next)) return
                    lineBreak()
                }

                else -> {
                    at++
                    when {
                        c in "([{" -> open++
                        c in ")]}" && open > 0 -> open--
                        c == '}' || (c == ':' && open == 0) -> return
                    }
                }
            }
        }
    }

    /** The prefix of the string whose quote is at [quote], lower-case; empty for none. */
    private fun prefixBefore(quote: Int): String {
        // One letter more than a prefix has, so that the end of a longer word is none. An f-string's `{` and what
        // opens it are before [quote], so there are that many characters.
        val before = text.substring(quote - MAX_PREFIX_LENGTH - 1, quote)
        val prefix = before.takeLastWhile { it.isLetter() }.lowercase()
        return if (prefix in STRING_PREFIXES) prefix else ""
    }
}
