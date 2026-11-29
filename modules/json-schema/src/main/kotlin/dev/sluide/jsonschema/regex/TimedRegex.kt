package dev.sluide.jsonschema.regex

import java.util.regex.Pattern

/** How a [TimedRegex] search ended. */
internal enum class MatchOutcome {
    /** The pattern was found in the text. */
    MATCH,

    /** The pattern is not in the text. */
    NO_MATCH,

    /** The budget ran out before the answer was known. */
    TIMED_OUT,

    /** The `cancelled` callback said so before the answer was known. */
    CANCELLED,
}

/**
 * Regular expressions against text we do not control (schema patterns, the keys a person types) with a time bound: a
 * pattern such as `^(.*a){25}$` takes minutes on 30 characters, and the JDK matcher cannot be interrupted. The
 * matcher reads the text through a [Deadline], which looks at the clock and at `cancelled` every [CHECK_EVERY]-th read
 * and ends the search by an exception, so a short match is never cut and a long one costs next to nothing extra.
 */
internal object TimedRegex {
    const val CHECK_EVERY = 4096

    /**
     * Searches [pattern] anywhere in [input] for at most [budgetNanos] and ends early when [cancelled] turns true.
     * [cancelled] is asked only with the clock, so a match shorter than [CHECK_EVERY] reads always finishes.
     */
    fun find(
        pattern: Pattern,
        input: CharSequence,
        budgetNanos: Long,
        cancelled: () -> Boolean = { false },
    ): MatchOutcome {
        val deadline = System.nanoTime() + budgetNanos
        return try {
            if (pattern
                    .matcher(
                        Deadline(input, deadline, cancelled),
                    ).find()
            ) {
                MatchOutcome.MATCH
            } else {
                MatchOutcome.NO_MATCH
            }
        } catch (stop: Stop) {
            if (stop.byCancel) MatchOutcome.CANCELLED else MatchOutcome.TIMED_OUT
        }
    }

    /** Ends a search from inside the matcher; carries no stack trace. */
    internal class Stop(
        val byCancel: Boolean,
    ) : RuntimeException(null, null, false, false)

    /** The input as the matcher sees it; every [CHECK_EVERY]-th read looks at the clock and at [cancelled]. */
    internal class Deadline(
        private val text: CharSequence,
        private val deadline: Long,
        private val cancelled: () -> Boolean = { false },
    ) : CharSequence {
        private var reads = 0

        override val length: Int get() = text.length

        override fun get(index: Int): Char {
            if (++reads % CHECK_EVERY == 0) {
                if (cancelled()) throw Stop(byCancel = true)
                if (System.nanoTime() > deadline) throw Stop(byCancel = false)
            }
            return text[index]
        }

        override fun subSequence(
            startIndex: Int,
            endIndex: Int,
        ): CharSequence = Deadline(text.subSequence(startIndex, endIndex), deadline, cancelled)

        override fun toString() = text.toString()
    }
}
