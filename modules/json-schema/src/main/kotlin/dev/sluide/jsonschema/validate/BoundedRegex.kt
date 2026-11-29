package dev.sluide.jsonschema.validate

import com.networknt.schema.regex.RegularExpression
import com.networknt.schema.regex.RegularExpressionFactory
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
                try {
                    compiled.matcher(Deadline(input, System.nanoTime() + budgetMillis * NANOS_PER_MILLI)).find()
                } catch (_: Timeout) {
                    skipped.set(true)
                    onTimeout()
                    true
                }
            }
        }
    }

    internal class Timeout : RuntimeException(null, null, false, false)

    // The input as the matcher sees it; every CHECK_EVERY-th read looks at the clock, which costs next to nothing.
    internal class Deadline(
        private val text: CharSequence,
        private val deadline: Long,
    ) : CharSequence {
        private var reads = 0

        override val length: Int get() = text.length

        override fun get(index: Int): Char {
            if (++reads % CHECK_EVERY == 0 && System.nanoTime() > deadline) throw Timeout()
            return text[index]
        }

        override fun subSequence(
            startIndex: Int,
            endIndex: Int,
        ): CharSequence = Deadline(text.subSequence(startIndex, endIndex), deadline)

        override fun toString() = text.toString()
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
        private const val CHECK_EVERY = 4096
        private val log = System.getLogger(BoundedRegex::class.java.name)
        internal val once = OnceLog { log.log(System.Logger.Level.WARNING, it) }

        /** The factory the compiled schemas use: 200 ms for each match. */
        val standard = BoundedRegex(200, once::timedOut)
    }
}
