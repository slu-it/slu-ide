package dev.sluide.testruns

import dev.sluide.testruns.process.withoutEscapes

/**
 * This event with the terminal's escape sequences dropped from its texts, by the rule for output lines: tools colour the
 * messages they write into a report too. Ids and suite keys stay as they are, since the tool gets them back.
 */
internal fun TestEvent.withoutEscapes(): TestEvent =
    when (this) {
        is TestEvent.SuiteStarted -> {
            copy(label = withoutEscapes(label))
        }

        is TestEvent.TestStarted -> {
            copy(path = path?.map(::withoutEscapes))
        }

        is TestEvent.TestFinished -> {
            copy(detail = detail?.let(::withoutEscapes), path = path?.map(::withoutEscapes))
        }

        is TestEvent.TestOutput -> {
            copy(text = withoutEscapes(text))
        }

        is TestEvent.SuiteFinished -> {
            this
        }

        is TestEvent.BuildFailed -> {
            copy(message = withoutEscapes(message), headline = withoutEscapes(headline))
        }
    }
