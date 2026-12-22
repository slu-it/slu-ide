package dev.sluide.testruns

/**
 * A finished run as the engine shows it, for a parser's tests: the real [TestRunState], fed with the [parser]'s events
 * as `TestRuns` feeds it, on the calling thread and without a process. The output's [lines] come first, then the
 * [report]'s; the run ends with [exit], [stopped] if Thoreau stopped it.
 */
class TestRunReplay(
    parser: TestOutputParser,
    report: List<String> = emptyList(),
    lines: List<String> = emptyList(),
    exit: Int = 0,
    stopped: Boolean = false,
) {
    val state = TestRunState("tests")

    /** Every event the parser returned, as it returned it. */
    val events = mutableListOf<TestEvent>()

    init {
        state.started()
        for (line in lines) {
            val parsed = parser.line(line)
            events += parsed
            state.update(listOf(line), parsed)
        }
        for (line in report) apply(parser.report(line))
        apply(parser.ended(exit))
        state.ended(exit, stopped)
    }

    private fun apply(parsed: List<TestEvent>) {
        events += parsed
        state.update(emptyList(), parsed.map(TestEvent::withoutEscapes))
    }

    val status: TestRunStatus get() = state.status.get()

    /** Passed, failed, ignored. */
    val counts: Triple<Int, Int, Int> get() = Triple(state.passed.get(), state.failed.get(), state.ignored.get())

    /** The results tree, a line per node: indent, label, status and detail. */
    fun tree(): List<String> = buildList { state.suites.forEach { add(it, 0) } }

    private fun MutableList<String>.add(
        node: TestNode,
        depth: Int,
    ) {
        val detail =
            node.detail
                .get()
                ?.let { " ($it)" }
                .orEmpty()
        add("  ".repeat(depth) + "${node.label} ${node.status.get()}$detail")
        node.children.forEach { add(it, depth + 1) }
    }
}
