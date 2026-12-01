package dev.sluide.editors.core.highlight

import dev.sluide.editors.core.SyntaxHighlighter
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/**
 * Asserts that [highlighter] highlights [text] within [limit]: large files and long lines highlight in time linear in
 * their size (no comparison of every span with every other one, no regex that backtracks over a long line or recurses
 * per character). The bounds are generous, so that a slow machine does not fail them; the quadratic versions took from
 * 5 to over 30 seconds. A busy CI runner still took 3.1 s once for a linear highlighter that takes 0.6 s alone: the
 * fastest of up to three runs counts.
 */
fun assertFast(
    name: String,
    highlighter: SyntaxHighlighter,
    text: String,
    limit: Duration = 3.seconds,
) {
    highlighter.highlight("warm up\n")
    val runs = mutableListOf<Duration>()
    while (runs.size < 3 && runs.none { it < limit }) runs += measureTime { highlighter.highlight(text) }
    assertTrue(runs.any { it < limit }, "$name took $runs")
}

/** [line] and a line break, [count] times: a large file for [assertFast]. */
fun lines(
    line: String,
    count: Int = 50_000,
) = (line + "\n").repeat(count)
