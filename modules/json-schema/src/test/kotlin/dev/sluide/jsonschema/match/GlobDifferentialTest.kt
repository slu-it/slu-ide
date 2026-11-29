package dev.sluide.jsonschema.match

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.Random
import java.util.regex.Pattern

/**
 * The matcher against a regular expression made from the same pattern, on many small random patterns and paths: the
 * rules for `*`, `**`, `**` + `/`, `?` and classes, with their memo, must give what the plain regex gives.
 */
class GlobDifferentialTest {
    private val pieces = listOf("a", "b", "/", "*", "**", "**/", "?", "[ab]", "[!a]", "[a-b]", "[^b]")

    private fun regexOf(pieces: List<String>): Pattern {
        val body =
            pieces.joinToString("") {
                when (it) {
                    "**/" -> "(?:.*/)?"
                    "**" -> ".*"
                    "*" -> "[^/]*"
                    "?" -> "[^/]"
                    "[!a]" -> "[^a/]"
                    "[^b]" -> "[^b/]"
                    else -> if (it.startsWith("[")) it else Pattern.quote(it)
                }
            }
        return Pattern.compile(body, Pattern.DOTALL)
    }

    /** What a pattern means: it must match from the start of the path or right after a slash, up to the end. */
    private fun reference(
        regex: Pattern,
        path: String,
        anchored: Boolean,
    ): Boolean {
        val starts = if (anchored) listOf(0) else listOf(0) + path.indices.filter { path[it] == '/' }.map { it + 1 }
        return starts.any { regex.matcher(path.substring(it)).matches() }
    }

    @Test
    fun `the glob matcher agrees with a regular expression on random patterns and paths`() {
        val random = Random(20261129)
        val alphabet = listOf("a", "b", "/")
        var matched = 0
        var different = 0
        repeat(4000) {
            val parts = List(1 + random.nextInt(6)) { pieces[random.nextInt(pieces.size)] }
            // `***` is read as `**` and `**` + `/` as one piece: leave out what the reference does not spell alike.
            val clash =
                parts.zipWithNext().any { (x, y) ->
                    (x.startsWith("*") && y.startsWith("*")) ||
                        (x == "**" && y == "/")
                }
            if (clash) return@repeat
            val glob = Glob(parts.joinToString(""))
            val regex = regexOf(parts)
            repeat(25) {
                val path = (1..random.nextInt(8)).joinToString("") { alphabet[random.nextInt(alphabet.size)] }
                val expected = reference(regex, path, parts.first() == "/")
                if (expected) matched++ else different++
                assertEquals(expected, glob.matches(path), "${parts.joinToString("")} on $path")
            }
        }
        // Both answers must have been seen a good many times, or the test says nothing.
        assertEquals(true, matched > 2000 && different > 2000, "matched $matched, not $different")
    }
}
