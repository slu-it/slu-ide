package dev.sluide.pythontests

// The classes, functions and main blocks of a Python text, nested by indentation.

internal enum class BlockKind { MODULE, CLASS, FUNCTION, MAIN }

internal class Block(
    val kind: BlockKind,
    val name: String,
    val indent: Int,
    val nameLine: Int,
    /** The line of the first decorator, else of the header. */
    val firstLine: Int,
) {
    var lastLine = nameLine
    val children = mutableListOf<Block>()

    var isFixture = false
    var isDataclass = false
    var isTestCase = false

    // What follows is inherited from the bases of the same file too.

    /** pytest cannot make an instance: `__init__` or `__new__`, of its own or a built-in's or dataclass's. */
    var hasConstructor = false

    /** Is or derives from an enum, a protocol or a named tuple. */
    var hasDataBase = false

    /** `__test__`, as the last assignment leaves it; null without one. */
    var testFlag: Boolean? = null

    /** The classes defined directly in this block, by name. */
    val classes = HashMap<String, Block>()
}

/** Python refuses deeper indentation, so deeper blocks are not told apart. */
private const val MAX_DEPTH = 100

private val DATA_BASES = listOf("Enum", "Flag", "Protocol", "NamedTuple")
private val CONSTRUCTORS = setOf("__init__", "__new__")

/** Deriving from one of Python's built-in exceptions brings its constructor. */
private val BUILTIN_EXCEPTIONS =
    (
        "ArithmeticError AssertionError AttributeError BaseException BaseExceptionGroup BlockingIOError " +
            "BrokenPipeError BufferError BytesWarning ChildProcessError ConnectionAbortedError ConnectionError " +
            "ConnectionRefusedError ConnectionResetError DeprecationWarning EOFError EncodingWarning " +
            "EnvironmentError Exception ExceptionGroup FileExistsError FileNotFoundError FloatingPointError " +
            "FutureWarning GeneratorExit IOError ImportError ImportWarning IndentationError IndexError " +
            "InterruptedError IsADirectoryError KeyError KeyboardInterrupt LookupError MemoryError " +
            "ModuleNotFoundError NameError NotADirectoryError NotImplementedError OSError OverflowError " +
            "PendingDeprecationWarning PermissionError ProcessLookupError PythonFinalizationError " +
            "RecursionError ReferenceError " +
            "ResourceWarning RuntimeError RuntimeWarning StopAsyncIteration StopIteration SyntaxError " +
            "SyntaxWarning SystemError SystemExit TabError TimeoutError TypeError UnboundLocalError " +
            "UnicodeDecodeError UnicodeEncodeError UnicodeError UnicodeTranslateError UnicodeWarning UserWarning " +
            "ValueError Warning ZeroDivisionError"
    ).split(' ').toSet()

private val DATACLASS_DECORATORS = setOf("dataclass", "dataclasses.dataclass")

/**
 * Builds the tree of blocks. `if`, `try`, `with` and loops open none: what they hold belongs to the class or module
 * around them.
 */
internal class Outline {
    private val module = Block(BlockKind.MODULE, "", -1, 0, 0)
    private val open = mutableListOf(module)

    private val decorators = mutableListOf<String>()
    private var decoratedFrom: Int? = null

    fun read(text: String): Block {
        val lexer = PythonLexer(text)
        while (true) {
            val line = lexer.next() ?: break
            read(line)
        }
        close(0)
        return module
    }

    /** Closes the blocks that a line at [indent] is no part of. */
    private fun close(indent: Int) {
        // The module's indent is below every line's.
        while (indent <= open.last().indent) {
            val closed = open.removeLast()
            open.last().lastLine = closed.lastLine
        }
    }

    private fun read(line: LogicalLine) {
        close(line.indent)
        val block = open.last()
        block.lastLine = line.lastLine
        val tokens = line.tokens
        val first = tokens.first()
        if (first.text == "@") {
            decorators.add(dottedName(tokens, 1))
            if (decoratedFrom == null) decoratedFrom = first.line
            return
        }
        val defAt = if (first.text == "async") 1 else 0
        when {
            tokens.isAt(defAt, "def") -> function(line, defAt + 1)

            first.text == "class" -> klass(line)

            line.indent == 0 && isMainGuard(tokens) -> mainBlock(line)

            // Only a class's flag is ever read.
            else -> testFlag(block, tokens)
        }
        decorators.clear()
        decoratedFrom = null
    }

    private fun add(
        block: Block,
        line: LogicalLine,
    ) {
        if (open.size > MAX_DEPTH) return
        block.lastLine = line.lastLine
        open.last().children.add(block)
        open.add(block)
    }

    private fun block(
        kind: BlockKind,
        name: Token,
        line: LogicalLine,
    ) = Block(kind, name.text, line.indent, name.line, decoratedFrom ?: line.tokens.first().line)

    private fun function(
        line: LogicalLine,
        nameAt: Int,
    ) {
        if (nameAt >= line.tokens.size || !line.tokens[nameAt].isName) return
        val name = line.tokens[nameAt]
        val function = block(BlockKind.FUNCTION, name, line)
        function.isFixture = decorators.any { it.substringAfterLast('.') == "fixture" }
        if (function.name in CONSTRUCTORS) open.last().hasConstructor = true
        add(function, line)
    }

    private fun klass(line: LogicalLine) {
        val tokens = line.tokens
        if (tokens.size <= 1 || !tokens[1].isName) return
        val name = tokens[1]
        val klass = block(BlockKind.CLASS, name, line)
        var at = 2
        if (tokens.isAt(at, "[")) at = closing(tokens, at) + 1
        val bases = mutableListOf<String>()
        if (tokens.isAt(at, "(")) {
            val end = closing(tokens, at)
            arguments(tokens.subList(at + 1, minOf(end, tokens.size))).mapNotNullTo(bases, ::baseName)
            at = end + 1
        }
        klass.isDataclass = decorators.any { it in DATACLASS_DECORATORS }
        inherit(klass, bases)
        open.last().classes[klass.name] = klass
        // The body of a one-line class follows the colon.
        if (tokens.isAt(at, ":")) testFlag(klass, tokens.subList(at + 1, tokens.size))
        add(klass, line)
    }

    /**
     * What [klass] has from its [bases]. What it has is known when it is read: a base of this file ends before, and
     * no chain of bases is followed, so none can cycle.
     */
    private fun inherit(
        klass: Block,
        bases: List<String>,
    ) {
        // The nearest definition around counts.
        val local = bases.map { name -> open.asReversed().firstNotNullOfOrNull { it.classes[name] } }
        val named = bases.map { it.substringAfterLast('.') }
        klass.isTestCase = named.any { it.endsWith("TestCase") } || local.any { it?.isTestCase == true }
        klass.hasDataBase =
            named.any { base -> DATA_BASES.any(base::endsWith) } || local.any { it?.hasDataBase == true }
        klass.hasConstructor =
            klass.isDataclass ||
            bases.indices.any { local[it]?.hasConstructor ?: (bases[it] in BUILTIN_EXCEPTIONS) }
        // The first base that sets it wins, as in Python's order of the bases.
        klass.testFlag = local.firstNotNullOfOrNull { it?.testFlag }
    }

    private fun mainBlock(line: LogicalLine) {
        val start = line.tokens.first().line
        add(Block(BlockKind.MAIN, "", 0, start, start), line)
    }

    private fun testFlag(
        klass: Block,
        tokens: List<Token>,
    ) {
        // Simple statements may share a line.
        val statement = ArrayList<Token>()
        for (token in tokens) {
            if (token.text != ";") {
                statement.add(token)
                continue
            }
            assignment(klass, statement)
            statement.clear()
        }
        assignment(klass, statement)
    }

    /** `__test__ = False`, also annotated: `__test__: bool = False`. */
    private fun assignment(
        klass: Block,
        statement: List<Token>,
    ) {
        val equals = statement.indexOfFirst { it.text == "=" }
        if (equals < 1 || statement[0].text != "__test__") return
        if (statement.isAt(equals + 1, "False")) klass.testFlag = false
        if (statement.isAt(equals + 1, "True")) klass.testFlag = true
    }
}

private fun List<Token>.isAt(
    index: Int,
    text: String,
) = index < size && this[index].text == text

/** `if __name__ == "__main__":`, the operands in either order, in parentheses or not. */
private fun isMainGuard(tokens: List<Token>): Boolean {
    if (tokens.first().text != "if") return false
    var from = 1
    var to = tokens.indexOfFirst { it.text == ":" }
    // Without a colon `to` is -1. Indices, not sublists: dropping a pair of parentheses at a time must not copy what is left.
    while (from < to && tokens[from].text == "(" && tokens[to - 1].text == ")") {
        from++
        to--
    }
    if (to - from != 3 || tokens[from + 1].text != "==") return false
    return setOf(tokens[from].text, tokens[from + 2].text) == setOf("__name__", "\"__main__")
}

/** The dotted name that starts at [from]; empty if there is none. */
private fun dottedName(
    tokens: List<Token>,
    from: Int,
): String {
    val name = StringBuilder()
    var at = from
    while (at < tokens.size && tokens[at].isName) {
        name.append(tokens[at].text)
        if (!tokens.isAt(at + 1, ".")) break
        name.append('.')
        at += 2
    }
    return name.toString()
}

private val OPENING = setOf("(", "[", "{")
private val CLOSING = setOf(")", "]", "}")

private fun nesting(token: Token) =
    when (token.text) {
        in OPENING -> 1
        in CLOSING -> -1
        else -> 0
    }

/** The index of the bracket that closes the one at [open]; the size of [tokens] if none does. */
private fun closing(
    tokens: List<Token>,
    open: Int,
): Int {
    var depth = 0
    for (at in open until tokens.size) {
        depth += nesting(tokens[at])
        if (depth == 0) return at
    }
    return tokens.size
}

/** [tokens] split at the commas outside of brackets. */
private fun arguments(tokens: List<Token>): List<List<Token>> {
    val arguments = mutableListOf<List<Token>>()
    var depth = 0
    var start = 0
    tokens.forEachIndexed { at, token ->
        depth += nesting(token)
        if (depth == 0 && token.text == ",") {
            arguments.add(tokens.subList(start, at))
            start = at + 1
        }
    }
    arguments.add(tokens.subList(start, tokens.size))
    return arguments
}

/** The class a base argument names (`a.B`, `a.B[int]`); null for keywords and calls, empty for what names none. */
private fun baseName(argument: List<Token>): String? {
    val name = dottedName(argument, 0)
    val after = name.count { it == '.' } * 2 + 1
    return name.takeUnless { argument.size > after && argument[after].text != "[" }
}
