package dev.sluide.fileviewers.highlight

import dev.sluide.fileviewers.HighlightSpan
import dev.sluide.fileviewers.SyntaxHighlighter
import dev.sluide.fileviewers.TokenStyle
import org.fife.ui.rsyntaxtextarea.SyntaxConstants
import org.fife.ui.rsyntaxtextarea.Token
import org.fife.ui.rsyntaxtextarea.TokenMaker
import org.fife.ui.rsyntaxtextarea.TokenMakerBase
import org.fife.ui.rsyntaxtextarea.TokenMakerFactory
import org.fife.ui.rsyntaxtextarea.TokenTypes
import java.util.TreeMap
import javax.swing.text.Segment

/**
 * [SyntaxHighlighter] based on the lexers of RSyntaxTextArea (ADR 0005). Only the lexers are used, no Swing
 * component. [syntaxStyle] is one of the `SyntaxConstants.SYNTAX_STYLE_*` values, e.g. `"text/python"`.
 *
 * Some lexers lag behind their language, so they can be corrected:
 * - [keywords], [types] and [builtins] override the lexer's style for these words;
 * - [tokenStyles] overrides the style of whole token types; `null` leaves that token type unstyled;
 * - an identifier in [stringPrefixes] directly before a string (like the `f` of `f'…'`) is part of the string;
 * - [rawStringDelimiter] (e.g. Kotlin's `"""`) marks everything up to the closing delimiter as string, for lexers
 *   that do not know multi-line raw strings;
 * - [lexerMasks] are regexes whose matches the lexer sees as blanks, for text it misreads and a line rule can style
 *   afterwards: Rust's `'a` lifetimes, which the lexer takes for the start of a character literal, or the `'` of C++'s
 *   `1'000`; every other offset stays the same;
 * - [lineRules] are regexes applied to every line; text in a named group whose name is a [TokenStyle.styleClass]
 *   (e.g. `(?<property>…)`) gets that style and replaces the lexer's spans there, except where the lexer found one
 *   of the [keptStyles] (by default comments and strings, so that e.g. a `<b>` in a string is no tag). A lexed span
 *   under a rule's span is dropped;
 * - a rule span whose style is in [stringStyles] may also sit inside a lexed string (a variable in `"…$x…"`), which
 *   then keeps the parts around it; such a span still keeps clear of the other [keptStyles], and all other rule spans
 *   keep clear of strings too.
 *
 * Lexer errors are never shown: a viewer must not flag valid code that a lexer does not know yet.
 *
 * The configured languages are in the companion object, so RSyntaxTextArea stays confined to the `highlight` package.
 */
internal class RSyntaxHighlighter(
    private val syntaxStyle: String,
    private val keywords: Set<String> = emptySet(),
    private val types: Set<String> = emptySet(),
    private val builtins: Set<String> = emptySet(),
    private val tokenStyles: Map<Int, TokenStyle?> = emptyMap(),
    private val stringPrefixes: Set<String> = emptySet(),
    private val rawStringDelimiter: String? = null,
    private val lineRules: List<Regex> = emptyList(),
    private val lexerMasks: List<Regex> = emptyList(),
    private val keptStyles: Set<TokenStyle> = setOf(TokenStyle.COMMENT, TokenStyle.STRING),
    private val stringStyles: Set<TokenStyle> = emptySet(),
) : SyntaxHighlighter {
    /** For each line rule, the styles that have a named group in it. */
    private val ruleStyles: List<Pair<Regex, List<TokenStyle>>> =
        lineRules.map { rule -> rule to TokenStyle.entries.filter { "(?<${it.styleClass}>" in rule.pattern } }

    override fun highlight(text: String): List<HighlightSpan> {
        val lexed = lex(text)
        if (lineRules.isEmpty()) return lexed
        // All three lists are sorted and free of overlaps, so each step is one pass over them.
        val kept = lexed.filter { it.style in keptStyles }
        val (inStrings, others) = applyLineRules(text).partition { it.style in stringStyles }
        val ruledInStrings = inStrings.withoutOverlapsWith(kept.filter { it.style != TokenStyle.STRING })
        val ruledOthers = others.withoutOverlapsWith(kept)
        val ruled = merge(ruledInStrings, ruledOthers)
        return merge(
            lexed.withoutOverlapsWith(ruledOthers).withoutOverlapsWith(ruledInStrings, splitStrings = true),
            ruled,
        )
    }

    /** The spans of all line rules, sorted; an earlier rule's span wins over a later one's overlapping it. */
    private fun applyLineRules(text: String): List<HighlightSpan> {
        // By start; spans do not overlap, so their starts differ and the neighbours tell whether a new one overlaps.
        val spans = TreeMap<Int, HighlightSpan>()
        var lineStart = 0
        for (line in text.split('\n')) {
            val content = line.removeSuffix("\r")
            for ((rule, styles) in ruleStyles) {
                for (match in rule.findAll(content)) {
                    for (style in styles) {
                        val range = match.groups[style.styleClass]?.range ?: continue
                        if (range.isEmpty()) continue
                        val span = HighlightSpan(lineStart + range.first, lineStart + range.last + 1, style)
                        val before = spans.floorEntry(span.start)?.value
                        val after = spans.ceilingEntry(span.start)?.value
                        if ((before == null || before.end <= span.start) &&
                            (after == null || after.start >= span.end)
                        ) {
                            spans[span.start] = span
                        }
                    }
                }
            }
            lineStart += line.length + 1
        }
        return spans.values.toList()
    }

    /**
     * These sorted, disjoint spans without those overlapping one of the sorted, disjoint [others]; with
     * [splitStrings] a string span keeps the parts outside of them.
     */
    private fun List<HighlightSpan>.withoutOverlapsWith(
        others: List<HighlightSpan>,
        splitStrings: Boolean = false,
    ): List<HighlightSpan> {
        var next = 0
        val result = ArrayList<HighlightSpan>(size)
        for (span in this) {
            // Spans of [others] ending before this one starts cannot overlap any later span either.
            while (next < others.size && others[next].end <= span.start) next++
            if (next == others.size || others[next].start >= span.end) {
                result += span
            } else if (splitStrings && span.style == TokenStyle.STRING) {
                var position = span.start
                var i = next
                while (i < others.size && others[i].start < span.end) {
                    if (others[i].start > position) result += HighlightSpan(position, others[i].start, span.style)
                    position = maxOf(position, others[i].end)
                    i++
                }
                if (position < span.end) result += HighlightSpan(position, span.end, span.style)
            }
        }
        return result
    }

    /** The spans of two sorted lists that do not overlap each other, in one sorted list. */
    private fun merge(
        first: List<HighlightSpan>,
        second: List<HighlightSpan>,
    ): List<HighlightSpan> {
        val merged = ArrayList<HighlightSpan>(first.size + second.size)
        var i = 0
        var j = 0
        while (i < first.size || j < second.size) {
            merged +=
                if (j == second.size ||
                    (i < first.size && first[i].start < second[j].start)
                ) {
                    first[i++]
                } else {
                    second[j++]
                }
        }
        return merged
    }

    private fun lex(text: String): List<HighlightSpan> {
        // The plain lexer styles nothing, and takes quadratic time on long lines with many backslashes.
        if (syntaxStyle == SyntaxConstants.SYNTAX_STYLE_NONE) return emptyList()
        // Lexers keep state in their token list, so every call gets its own instance.
        val lexer = TokenMakerFactory.getDefaultInstance().getTokenMaker(syntaxStyle)
        TokenPool.growFaster(lexer, text.length)
        val chars = text.toCharArray()
        for (mask in lexerMasks) {
            for (match in mask.findAll(text)) {
                for (i in match.range) {
                    chars[i] = ' '
                }
            }
        }
        val spans = mutableListOf<HighlightSpan>()
        // Lexing goes line by line; `start` is where lexing continues, usually the start of a line.
        var start = 0
        // The last token type of a line tells the lexer how the next line starts, e.g. inside a """ string.
        var state = TokenTypes.NULL
        // Where the next raw string delimiter at or after `start` begins, -1 if there is none.
        var nextDelimiter = rawStringDelimiter?.let { text.indexOf(it) } ?: -1
        while (start <= chars.size) {
            val newline = text.indexOf('\n', start).let { if (it < 0) chars.size else it }
            val lineEnd = if (newline > start && chars[newline - 1] == '\r') newline - 1 else newline
            // Lexing stops right after the next raw string delimiter: lexing to the line end after each raw string
            // would take quadratic time on a line full of them. Where no raw string starts there (the delimiter is in
            // a comment, say), the whole line is lexed after all.
            if (nextDelimiter in 0..<start) rawStringDelimiter?.let { nextDelimiter = text.indexOf(it, start) }
            val segmentEnd = rawStringDelimiter?.let { nextDelimiter + it.length }?.takeIf { nextDelimiter >= 0 }
            val stopsEarly = segmentEnd != null && segmentEnd < lineEnd
            val spanCount = spans.size
            var (lastType, rawStringEnd) =
                lexSegment(lexer, text, chars, start, if (stopsEarly) segmentEnd else lineEnd, state, spans)
            if (stopsEarly && rawStringEnd < 0) {
                spans.subList(spanCount, spans.size).clear()
                lexSegment(lexer, text, chars, start, lineEnd, state, spans).let { (type, end) ->
                    lastType = type
                    rawStringEnd = end
                }
            }
            if (rawStringEnd >= 0) {
                // Continue right after the raw string, which may be on a later line, with a fresh lexer state.
                start = rawStringEnd
                state = TokenTypes.NULL
            } else {
                start = newline + 1
                state = lastType
            }
        }
        return spans
    }

    /**
     * Adds the spans of `chars[start, end)` lexed from [state] to [spans], up to the first raw string; returns the
     * last token type and the raw string's end offset, -1 without one.
     */
    private fun lexSegment(
        lexer: TokenMaker,
        text: String,
        chars: CharArray,
        start: Int,
        end: Int,
        state: Int,
        spans: MutableList<HighlightSpan>,
    ): Pair<Int, Int> {
        var token: Token? = lexer.getTokenList(Segment(chars, start, end - start), state, start)
        var lastType = TokenTypes.NULL
        while (token != null) {
            lastType = token.type
            // Some lexers end a line with an empty token that only carries state, e.g. Markdown after ```ts.
            if (token.isPaintable && token.length() > 0) {
                val rawStringEnd = rawStringEnd(text, token)
                if (rawStringEnd >= 0) {
                    spans += HighlightSpan(token.offset, rawStringEnd, TokenStyle.STRING)
                    return lastType to rawStringEnd
                }
                styleOf(token)?.let { spans += HighlightSpan(token.offset, token.offset + token.length(), it) }
            }
            token = token.nextToken
        }
        return lastType to -1
    }

    /** End offset of the raw string starting at [token], or -1 if [token] does not start one. */
    private fun rawStringEnd(
        text: String,
        token: Token,
    ): Int {
        val delimiter = rawStringDelimiter ?: return -1
        // Some lexers report the start of a raw string (Go's backtick) as an error token.
        val startsString = styleOf(token.type) == TokenStyle.STRING || token.type == TokenTypes.ERROR_IDENTIFIER
        if (!startsString || !text.startsWith(delimiter, token.offset)) return -1
        val close = text.indexOf(delimiter, token.offset + delimiter.length)
        if (close < 0) return text.length
        // Kotlin allows extra quotes right before the closing delimiter: """a"""" ends after the last quote.
        var end = close + delimiter.length
        while (end < text.length && text[end] == delimiter.last()) end++
        return end
    }

    private fun styleOf(token: Token): TokenStyle? {
        if (token.type !in wordTypes) return styleOf(token.type)
        val word = token.lexeme
        return when {
            word in builtins -> TokenStyle.BUILTIN
            word in keywords -> TokenStyle.KEYWORD
            word in types -> TokenStyle.TYPE
            word.lowercase() in stringPrefixes && isStringStart(token.nextToken) -> TokenStyle.STRING
            else -> styleOf(token.type)
        }
    }

    private val wordTypes =
        setOf(TokenTypes.IDENTIFIER, TokenTypes.RESERVED_WORD, TokenTypes.RESERVED_WORD_2, TokenTypes.FUNCTION)

    private fun isStringStart(token: Token?): Boolean = token != null && styleOf(token.type) == TokenStyle.STRING

    private fun styleOf(type: Int): TokenStyle? = if (type in tokenStyles) tokenStyles[type] else defaultStyleOf(type)

    private fun defaultStyleOf(type: Int): TokenStyle? =
        when (type) {
            TokenTypes.RESERVED_WORD, TokenTypes.RESERVED_WORD_2, TokenTypes.LITERAL_BOOLEAN,
            TokenTypes.PREPROCESSOR,
            -> TokenStyle.KEYWORD

            TokenTypes.DATA_TYPE -> TokenStyle.TYPE

            TokenTypes.FUNCTION -> TokenStyle.BUILTIN

            // Unterminated strings and numbers the lexer does not know (e.g. Python's 1_000) still look like these.
            TokenTypes.LITERAL_STRING_DOUBLE_QUOTE, TokenTypes.LITERAL_CHAR, TokenTypes.LITERAL_BACKQUOTE,
            TokenTypes.REGEX, TokenTypes.ERROR_STRING_DOUBLE, TokenTypes.ERROR_CHAR,
            -> TokenStyle.STRING

            TokenTypes.LITERAL_NUMBER_DECIMAL_INT, TokenTypes.LITERAL_NUMBER_FLOAT,
            TokenTypes.LITERAL_NUMBER_HEXADECIMAL, TokenTypes.ERROR_NUMBER_FORMAT,
            -> TokenStyle.NUMBER

            TokenTypes.COMMENT_EOL, TokenTypes.COMMENT_MULTILINE, TokenTypes.COMMENT_DOCUMENTATION,
            TokenTypes.COMMENT_KEYWORD, TokenTypes.COMMENT_MARKUP, TokenTypes.MARKUP_COMMENT,
            -> TokenStyle.COMMENT

            TokenTypes.ANNOTATION -> TokenStyle.ANNOTATION

            TokenTypes.OPERATOR -> TokenStyle.OPERATOR

            // Markup (XML, HTML): DTDs and processing instructions are shown like annotations, entities like numbers.
            TokenTypes.MARKUP_TAG_DELIMITER, TokenTypes.MARKUP_TAG_NAME, TokenTypes.MARKUP_CDATA_DELIMITER,
            -> TokenStyle.TAG

            TokenTypes.MARKUP_TAG_ATTRIBUTE -> TokenStyle.ATTRIBUTE

            TokenTypes.MARKUP_TAG_ATTRIBUTE_VALUE, TokenTypes.MARKUP_CDATA -> TokenStyle.STRING

            TokenTypes.MARKUP_DTD, TokenTypes.MARKUP_PROCESSING_INSTRUCTION -> TokenStyle.ANNOTATION

            TokenTypes.MARKUP_ENTITY_REFERENCE -> TokenStyle.NUMBER

            else -> null
        }

    /** The configured languages, defined by family in [WebLanguages], [ScriptLanguages] and so on. */
    companion object {
        // Getters, not fields: the language objects create their highlighters with this class, so fields here would
        // be read as `null` while a language object touched before this class is still being initialized.
        val java get() = ScriptLanguages.java
        val c get() = CompiledLanguages.c
        val cpp get() = CompiledLanguages.cpp
        val csharp get() = CompiledLanguages.csharp
        val go get() = CompiledLanguages.go
        val goMod get() = CompiledLanguages.goMod
        val rust get() = CompiledLanguages.rust
        val d get() = CompiledLanguages.d
        val scala get() = CompiledLanguages.scala
        val dart get() = CompiledLanguages.dart
        val visualBasic get() = CompiledLanguages.visualBasic
        val pascal get() = CompiledLanguages.pascal
        val fortran get() = CompiledLanguages.fortran
        val assembler get() = CompiledLanguages.assembler
        val vhdl get() = CompiledLanguages.vhdl
        val kotlin get() = ScriptLanguages.kotlin
        val groovy get() = ScriptLanguages.groovy
        val python get() = ScriptLanguages.python
        val ruby get() = DynamicLanguages.ruby
        val php get() = DynamicLanguages.php
        val perl get() = DynamicLanguages.perl
        val lua get() = DynamicLanguages.lua
        val clojure get() = DynamicLanguages.clojure
        val lisp get() = DynamicLanguages.lisp
        val tcl get() = DynamicLanguages.tcl
        val batch get() = DynamicLanguages.batch
        val sql get() = ScriptLanguages.sql
        val shell get() = ScriptLanguages.shell
        val powerShell get() = ScriptLanguages.powerShell

        val javaScript get() = WebLanguages.javaScript
        val javaScriptReact get() = WebLanguages.javaScriptReact
        val typeScript get() = WebLanguages.typeScript
        val typeScriptReact get() = WebLanguages.typeScriptReact
        val json get() = WebLanguages.json
        val xml get() = WebLanguages.xml
        val html get() = WebLanguages.html
        val protobuf get() = MarkupLanguages.protobuf
        val latex get() = MarkupLanguages.latex
        val handlebars get() = WebLanguages.handlebars
        val jsp get() = WebLanguages.jsp
        val dtd get() = WebLanguages.dtd
        val htaccess get() = WebLanguages.htaccess
        val singleFileComponent get() = WebLanguages.singleFileComponent
        val css get() = WebLanguages.css
        val less get() = WebLanguages.less
        val scss get() = WebLanguages.scss
        val sass get() = WebLanguages.sass

        val yaml get() = ConfigLanguages.yaml
        val dockerfile get() = ConfigLanguages.dockerfile
        val makefile get() = ConfigLanguages.makefile
        val ini get() = ConfigLanguages.ini
        val properties get() = ConfigLanguages.properties
        val codeowners get() = ConfigLanguages.codeowners
        val gitattributes get() = ConfigLanguages.gitattributes
        val mailmap get() = ConfigLanguages.mailmap
        val ignoreFile get() = ConfigLanguages.ignoreFile
        val blameIgnoreRevs get() = ConfigLanguages.blameIgnoreRevs
        val sshConfig get() = ConfigLanguages.sshConfig
        val caddyfile get() = ConfigLanguages.caddyfile
        val cookies get() = ConfigLanguages.cookies
        val env get() = ConfigLanguages.env
        val pem get() = ConfigLanguages.pem

        val markdown get() = MarkupLanguages.markdown
        val mdx get() = MarkupLanguages.mdx
        val mermaid get() = MarkupLanguages.mermaid
        val plantuml get() = MarkupLanguages.plantuml

        /** The highlighter for a code fence's [language] (` ```ts `), lower case, or `null` if there is none. */
        fun forLanguage(language: String): SyntaxHighlighter? = MarkupLanguages.forLanguage(language)
    }
}

/**
 * RSyntaxTextArea's token pool grows by 10 tokens at a time and copies all of them each time: quadratic time in the
 * tokens of a line, over a second for a minified line of 200,000 tokens, or for 80,000 blanks in a Handlebars
 * mustache, one token each. The pool is private, so [growFaster] replaces it by reflection with one that grows
 * in steps of a sixteenth of the text's length; should a later RSyntaxTextArea change it, lexers keep their own pool.
 */
private object TokenPool {
    private const val START_SIZE = 30
    private const val DEFAULT_INCREMENT = 10
    private const val MAX_INCREMENT = 8192

    private val field =
        runCatching { TokenMakerBase::class.java.getDeclaredField("tokenFactory").apply { isAccessible = true } }
            .getOrNull()
    private val constructor =
        runCatching {
            Class
                .forName("org.fife.ui.rsyntaxtextarea.DefaultTokenFactory")
                .getDeclaredConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .apply { isAccessible = true }
        }.getOrNull()

    fun growFaster(
        lexer: TokenMaker,
        textLength: Int,
    ) {
        val increment = (textLength / 16).coerceAtMost(MAX_INCREMENT)
        if (lexer !is TokenMakerBase || increment <= DEFAULT_INCREMENT) return
        val field = field ?: return
        val constructor = constructor ?: return
        runCatching { field.set(lexer, constructor.newInstance(START_SIZE, increment)) }
    }
}
