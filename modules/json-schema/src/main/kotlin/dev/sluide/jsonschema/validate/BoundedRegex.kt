package dev.sluide.jsonschema.validate

import com.networknt.schema.regex.RegularExpression
import com.networknt.schema.regex.RegularExpressionFactory
import dev.sluide.jsonschema.regex.MatchOutcome
import dev.sluide.jsonschema.regex.TimedRegex
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/**
 * The regular expressions of schema `pattern`s with a time bound: a hostile pattern such as `^(.*a){25}$` takes
 * minutes on 30 characters. Each match gets [budgetMillis]; a pattern that runs out is treated as passing from then on
 * (skipped for the life of the compiled schema) and [onTimeout] hears of it, without the pattern or the input. A
 * pattern the JDK cannot compile passes too: the schemas are written for other engines.
 */
internal class BoundedRegex(
    private val budgetMillis: Long,
    private val onTimeout: () -> Unit,
) : RegularExpressionFactory {
    override fun getRegularExpression(pattern: String): RegularExpression {
        val compiled =
            try {
                Pattern.compile(pattern)
            } catch (_: PatternSyntaxException) {
                return RegularExpression { true }
            }
        val skipped = AtomicBoolean()
        return RegularExpression { input -> matches(compiled, skipped, input) }
    }

    // A match inside the run of this thread: it ends with the run's budget or cancel and spends from the budget. Only
    // a match that is slow on its own (the run still has budget and is not cancelled) skips the pattern for good.
    private fun matches(
        compiled: Pattern,
        skipped: AtomicBoolean,
        input: String,
    ): Boolean {
        val run = PatternRun.current()
        if (skipped.get() || run?.over() == true) return true
        val started = System.nanoTime()
        val budget = minOf(budgetMillis * NANOS_PER_MILLI, run?.remainingNanos() ?: Long.MAX_VALUE)
        val outcome = TimedRegex.find(compiled, input, budget, if (run != null) run.cancelled else NEVER)
        run?.spend(System.nanoTime() - started)
        return when (outcome) {
            MatchOutcome.MATCH -> {
                true
            }

            MatchOutcome.NO_MATCH -> {
                false
            }

            MatchOutcome.CANCELLED -> {
                true
            }

            MatchOutcome.TIMED_OUT -> {
                if (run?.exhausted() != true) {
                    skipped.set(true)
                    onTimeout()
                }
                true
            }
        }
    }

    /** The one place a skipped pattern is logged, once for the process and with neither pattern nor text. */
    class OnceLog(
        private val sink: (String) -> Unit,
    ) {
        private val logged = AtomicBoolean()

        fun timedOut() {
            if (logged.compareAndSet(false, true)) sink(MESSAGE)
        }

        /** Lets the next timeout log again (for tests of the process-wide log). */
        internal fun reset() = logged.set(false)

        companion object {
            const val MESSAGE = "A schema pattern ran out of its time and is skipped."
        }
    }

    companion object {
        private const val NANOS_PER_MILLI = 1_000_000L
        private val NEVER: () -> Boolean = { false }
        private val log = System.getLogger(BoundedRegex::class.java.name)
        internal val once = OnceLog { log.log(System.Logger.Level.WARNING, it) }

        /** The factory the compiled schemas use: 200 ms for each match. */
        val standard = BoundedRegex(200, once::timedOut)
    }
}
