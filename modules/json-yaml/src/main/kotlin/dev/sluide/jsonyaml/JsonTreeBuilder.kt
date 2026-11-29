package dev.sluide.jsonyaml

/** Builds the value tree of one JSON text from the parser's callbacks; the open containers live in a list. */
internal class JsonTreeBuilder(
    private val text: String,
) : JsonHandler {
    private class Frame(
        val start: Int,
        val isObject: Boolean,
    ) {
        val members = ArrayList<JsonMember>()
        val items = ArrayList<JsonValue>()
        var key = ""
        var keyStart = 0
        var keyEnd = 0
    }

    private val stack = ArrayList<Frame>()
    private var numberStart = -1

    var root: JsonValue? = null
        private set

    override fun key(
        start: Int,
        end: Int,
    ) {
        val frame = stack.last()
        frame.key = JsonStrings.decode(text, start, end)
        frame.keyStart = start
        frame.keyEnd = end
    }

    override fun number(
        start: Int,
        end: Int,
    ) {
        numberStart = start
    }

    override fun beginObject(start: Int) {
        stack.add(Frame(start, true))
    }

    override fun beginArray(start: Int) {
        stack.add(Frame(start, false))
    }

    override fun endObject(end: Int) {
        val frame = stack.removeAt(stack.lastIndex)
        attach(JsonObject(frame.start, end, frame.members))
    }

    override fun endArray(end: Int) {
        val frame = stack.removeAt(stack.lastIndex)
        attach(JsonArray(frame.start, end, frame.items))
    }

    override fun value(
        start: Int,
        end: Int,
    ) {
        attach(JsonScalar(start, end, kindOf(start, end), scalarText(start, end)))
    }

    private fun kindOf(
        start: Int,
        end: Int,
    ): ScalarKind {
        if (numberStart == start) {
            val integer = (start until end).all { text[it] == '-' || text[it] in '0'..'9' }
            return if (integer) ScalarKind.INTEGER else ScalarKind.NUMBER
        }
        return when (text[start]) {
            '"' -> ScalarKind.STRING
            'n' -> ScalarKind.NULL
            else -> ScalarKind.BOOLEAN
        }
    }

    private fun scalarText(
        start: Int,
        end: Int,
    ) = if (text[start] == '"') JsonStrings.decode(text, start, end) else text.substring(start, end)

    private fun attach(value: JsonValue) {
        val frame = stack.lastOrNull()
        when {
            frame == null -> root = value
            frame.isObject -> frame.members.add(JsonMember(frame.key, frame.keyStart, frame.keyEnd, value))
            else -> frame.items.add(value)
        }
    }
}
