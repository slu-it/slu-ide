package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

/** Reformat must leave a comment where Sort Keys afterwards finds it attached to the same member. */
internal class YamlReformatSortKeysTest {
    private val indent = FormatIndent(false, 2)

    private fun applied(
        text: String,
        outcome: FormatOutcome?,
    ) = when (outcome) {
        is FormatOutcome.Changed -> text.replaceRange(outcome.start, outcome.end, outcome.text)
        else -> text
    }

    private fun reformatted(text: String) = applied(text, YamlFormat.reformat(text, indent, null, 0))

    private fun sorted(text: String) = applied(text, SortKeys.yaml(text, null, 0))

    @ParameterizedTest
    @ValueSource(
        strings = [
            "z:\n  b:\n    c: 1\n  # end of z\nd: 1\n",
            "z:\n    b:\n        c: 1\n    # end of z\nd: 1\n",
            "name: CI\njobs:\n  build:\n    steps:\n      - run: make\n  # deploy:\n  #   runs-on: ubuntu-latest\non: push\n",
        ],
    )
    fun `sorting after a reformat gives what sorting alone gives`(text: String) {
        assertEquals(sorted(reformatted(text)), reformatted(sorted(text)))
    }
}
