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
        return RegularExpression { input ->
            if (skipped.get()) {
                true
            } else {
                when (TimedRegex.find(compiled, input, budgetMillis * NANOS_PER_MILLI)) {
                    MatchOutcome.MATCH -> {
                        true
                    }

                    MatchOutcome.NO_MATCH -> {
                        false
                    }

                    MatchOutcome.TIMED_OUT, MatchOutcome.CANCELLED -> {
                        skipped.set(true)
                        onTimeout()
                        true
                    }
                }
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
        private val log = System.getLogger(BoundedRegex::class.java.name)
        internal val once = OnceLog { log.log(System.Logger.Level.WARNING, it) }

        /** The factory the compiled schemas use: 200 ms for each match. */
        val standard = BoundedRegex(200, once::timedOut)
    }
}
