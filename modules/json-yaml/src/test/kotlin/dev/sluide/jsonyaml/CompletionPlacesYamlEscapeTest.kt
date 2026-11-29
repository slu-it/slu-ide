package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** SnakeYAML throws a `NumberFormatException` for an escape cut off at the end of the text. */
class CompletionPlacesYamlEscapeTest {
    @Test
    fun `finds the place when the text behind the caret ends in a cut off escape`() {
        assertEquals(
            "«ke»\n\"\\x;0 KEY - keys= q=false i=[]",
            renderPlace("ke‸\\n\"\\x", true),
        )
    }
}
