package dev.sluide.jsonyaml

/**
 * The tokens of a valid JSON text range (comments included) in arrays, each with the line breaks before it and, for a
 * block comment, what follows it on its line. The reformatter looks ahead and back over this list; the text was
 * checked before, so there are no error tokens.
 */
internal class JsonTokenList(
    private val text: String,
    from: Int,
    to: Int,
    cancelled: () -> Boolean,
) {
    var size = 0
        private set

    /** True when [cancelled] said so while the list was built. */
    var stopped = false
        private set

    private var kinds = ByteArray(INITIAL)
    private var starts = IntArray(INITIAL)
    private var ends = IntArray(INITIAL)
    private var breaks = ByteArray(INITIAL)
    private var leads = ByteArray(INITIAL)

    init {
        build(from, to, cancelled)
        computeLeads()
    }

    fun kind(i: Int): JsonTokenKind = JsonTokenKind.entries[kinds[i].toInt()]

    fun start(i: Int) = starts[i]

    fun end(i: Int) = ends[i]

    /** The line breaks between the previous token and this one, 0, 1 or 2 (two or more). */
    fun lineBreaks(i: Int) = breaks[i].toInt()

    fun isComment(i: Int) = kind(i).let { it == JsonTokenKind.LINE_COMMENT || it == JsonTokenKind.BLOCK_COMMENT }

    /**
     * For a block comment followed on its line by a token (through other block comments): [BEFORE_COMMA] when that
     * token is a comma, [BEFORE_ITEM] for another one; [NOT_LEADING] when a line comment, a closing bracket, the end
     * or a line break follows, and for everything that is no block comment.
     */
    fun lead(i: Int) = leads[i].toInt()

    private fun build(
        from: Int,
        to: Int,
        cancelled: () -> Boolean,
    ) {
        val scanner = JsonScanner(text, to, from)
        var previousEnd = from
        while (true) {
            scanner.next()
            if (scanner.kind == JsonTokenKind.END || scanner.kind == JsonTokenKind.ERROR) return
            if (size % CANCEL_INTERVAL == CANCEL_INTERVAL - 1 && cancelled()) {
                stopped = true
                return
            }
            if (size == kinds.size) grow()
            kinds[size] = scanner.kind.ordinal.toByte()
            starts[size] = scanner.start
            ends[size] = scanner.end
            breaks[size] = countBreaks(previousEnd, scanner.start).toByte()
            previousEnd = scanner.end
            size++
        }
    }

    private fun grow() {
        val capacity = size * 2
        kinds = kinds.copyOf(capacity)
        starts = starts.copyOf(capacity)
        ends = ends.copyOf(capacity)
        breaks = breaks.copyOf(capacity)
        leads = leads.copyOf(capacity)
    }

    private fun countBreaks(
        from: Int,
        to: Int,
    ): Int {
        var count = 0
        var p = from
        while (p < to && count < 2) {
            val c = text[p]
            if (c == '\n' || (c == '\r' && (p + 1 >= to || text[p + 1] != '\n'))) count++
            p++
        }
        return count
    }

    private fun computeLeads() {
        for (i in size - 1 downTo 0) {
            if (kind(i) != JsonTokenKind.BLOCK_COMMENT || i + 1 >= size || breaks[i + 1].toInt() != 0) continue
            leads[i] =
                when (kind(i + 1)) {
                    JsonTokenKind.BLOCK_COMMENT -> leads[i + 1]
                    JsonTokenKind.LINE_COMMENT, JsonTokenKind.END_OBJECT, JsonTokenKind.END_ARRAY -> NOT_LEADING
                    JsonTokenKind.COMMA -> BEFORE_COMMA
                    else -> BEFORE_ITEM
                }.toByte()
        }
    }

    companion object {
        const val NOT_LEADING = 0
        const val BEFORE_COMMA = 1
        const val BEFORE_ITEM = 2
        private const val INITIAL = 64
        private const val CANCEL_INTERVAL = 1024
    }
}
