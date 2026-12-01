package dev.sluide.editors.simple

import dev.sluide.editors.core.highlight.lines
import dev.sluide.editors.simple.env.EnvValues
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/** Masking `.env` values takes time linear in the size of the file, also on long lines; the bound is generous. */
class EnvPerformanceTest {
    @Test
    fun `masking env values is linear too`() {
        val text = lines("export URL=https://x.y/a#b # c\nKEY=\"a # b\" # c\nMULTI=\"x\ny\" # z\n# OLD=1")
        val blanks = " ".repeat(80_000)
        val long = "a${blanks}b\n$blanks=x${blanks}y$blanks#z\n#${blanks}KEY$blanks=\"" + "\\\"".repeat(40_000) + "\n"
        for ((name, env) in listOf("env lines" to text, "env long lines" to long)) {
            val took = measureTime { EnvValues.ranges(env) }
            assertTrue(took < 3.seconds, "$name took $took")
        }
    }
}
