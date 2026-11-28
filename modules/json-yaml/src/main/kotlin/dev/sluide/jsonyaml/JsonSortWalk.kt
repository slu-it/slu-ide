package dev.sluide.jsonyaml

/**
 * Walks the tokens of valid JSON (iteratively: the nesting lives in a list) and plans every object that has to move:
 * [roots] are the planned groups outside any other planned group, in text order. Arrays keep their order; the objects
 * in them are planned.
 */
internal class JsonSortWalk(
    private val text: String,
    private val tracker: CaretTracker,
    private val cancelled: () -> Boolean,
) {
    val roots = ArrayList<SortGroup>()

    private enum class State { GAP, KEY_SEEN, VALUE }

    private class Frame(
        val openEnd: Int,
    ) {
        val members = ArrayList<SortMember>()
        var nested: MutableList<SortGroup> = ArrayList()
        var state = State.GAP
        var arrayDepth = 0
        var key = ""
        var keyStart = 0
    }

    private val tokenize: (Int, Int, GapTokens) -> Unit = { from, to, tokens -> gapTokens(from, to, tokens) }
    private var tokenCount = 0

    /** Plans the objects in `text[from, to)`; false once cancelled. */
    fun scan(
        from: Int,
        to: Int,
    ): Boolean {
        val scanner = JsonScanner(text, to, from)
        val stack = ArrayList<Frame>()
        while (true) {
            scanner.next()
            if (++tokenCount % CANCEL_INTERVAL == 0 && cancelled()) return false
            val frame = stack.lastOrNull()
            when (scanner.kind) {
                JsonTokenKind.END -> {
                    return true
                }

                JsonTokenKind.BEGIN_OBJECT -> {
                    stack.add(Frame(scanner.end))
                }

                JsonTokenKind.END_OBJECT -> {
                    val done = stack.removeAt(stack.size - 1)
                    val groups = finish(done, scanner.start)
                    val parent = stack.lastOrNull()
                    if (parent == null) {
                        roots.addAll(groups)
                    } else {
                        adopt(parent, groups)
                        if (parent.state == State.VALUE && parent.arrayDepth == 0) valueDone(parent, scanner.end)
                    }
                }

                JsonTokenKind.BEGIN_ARRAY -> {
                    if (frame != null && frame.state == State.VALUE) frame.arrayDepth++
                }

                JsonTokenKind.END_ARRAY -> {
                    if (frame != null && frame.state == State.VALUE && --frame.arrayDepth == 0) {
                        valueDone(frame, scanner.end)
                    }
                }

                JsonTokenKind.COLON -> {
                    if (frame != null && frame.state == State.KEY_SEEN) frame.state = State.VALUE
                }

                JsonTokenKind.STRING -> {
                    if (frame != null && frame.arrayDepth == 0) {
                        if (frame.state == State.GAP) {
                            frame.keyStart = scanner.start
                            frame.key = JsonStrings.decode(text, scanner.start, scanner.end)
                            frame.state = State.KEY_SEEN
                        } else if (frame.state == State.VALUE) {
                            valueDone(frame, scanner.end)
                        }
                    }
                }

                JsonTokenKind.NUMBER, JsonTokenKind.TRUE, JsonTokenKind.FALSE, JsonTokenKind.NULL -> {
                    if (frame != null && frame.state == State.VALUE && frame.arrayDepth == 0) {
                        valueDone(frame, scanner.end)
                    }
                }

                else -> {}
            }
        }
    }

    private fun adopt(
        parent: Frame,
        groups: MutableList<SortGroup>,
    ) {
        if (parent.nested.isEmpty()) parent.nested = groups else parent.nested.addAll(groups)
    }

    private fun valueDone(
        frame: Frame,
        end: Int,
    ) {
        frame.members.add(SortMember(frame.key, 1, frame.keyStart, end, frame.nested))
        frame.nested = ArrayList()
        frame.state = State.GAP
    }

    /** The groups an object leaves behind: its own planned group, or those of its members when it stays as it is. */
    private fun finish(
        frame: Frame,
        closeStart: Int,
    ): MutableList<SortGroup> {
        val members = frame.members
        val order = if (members.size < 2) null else ContainerPlan.order(members)
        if (order == null) return ContainerPlan.flatten(members)
        ContainerPlan.resolve(text, members, tokenize, frame.openEnd, closeStart, -1)
        return mutableListOf(ContainerPlan.planCommas(text, members, order, frame.openEnd, closeStart, tracker))
    }

    private fun gapTokens(
        from: Int,
        to: Int,
        into: GapTokens,
    ) {
        into.clear()
        val scanner = JsonScanner(text, to, from)
        while (true) {
            scanner.next()
            when (scanner.kind) {
                JsonTokenKind.COMMA -> into.add(scanner.start, scanner.end, GapTokens.COMMA)
                JsonTokenKind.LINE_COMMENT -> into.add(scanner.start, scanner.end, GapTokens.LINE)
                JsonTokenKind.BLOCK_COMMENT -> into.add(scanner.start, scanner.end, GapTokens.BLOCK)
                else -> return
            }
        }
    }

    private companion object {
        const val CANCEL_INTERVAL = 1024
    }
}
