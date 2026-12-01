package dev.sluide.dockersandbox.ask

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import kotlin.test.Test
import kotlin.test.assertEquals

internal class ClaudeStateTest {
    private class Block(
        val label: String,
        val title: String,
        val bracketedPaste: Boolean,
        val lines: List<String>,
    )

    private fun readBlocks(file: String): List<Block> {
        val text = checkNotNull(javaClass.getResource("/claude-code/$file.screens.txt")).readText()
        val header = Regex("""^=== (.*?)  \[title='(.*)' bp=(True|False)] @[\d.]+s ===$""")
        val blocks = mutableListOf<Block>()
        var head: MatchResult? = null
        var lines = mutableListOf<String>()

        fun close() {
            head?.let { blocks += Block(it.groupValues[1], it.groupValues[2], it.groupValues[3] == "True", lines) }
        }
        for (line in text.split("\n")) {
            val m = header.matchEntire(line)
            if (m != null) {
                close()
                head = m
                lines = mutableListOf()
            } else {
                lines.add(line)
            }
        }
        close()
        return blocks
    }

    @ParameterizedTest(name = "{0} / {1} -> {2}")
    @MethodSource("recordedDumps")
    fun `a recorded dump gives the state the spike measured`(
        file: String,
        label: String,
        expected: ClaudeState,
    ) {
        val block = readBlocks(file).single { it.label == label }
        assertEquals(expected, claudeState(block.title, block.bracketedPaste, false, block.lines))
    }

    @Test
    fun `every dump of a fixture file is in the expected table`() {
        for ((file, expected) in RECORDED) {
            assertEquals(expected.map { it.first }, readBlocks(file).map { it.label }, file)
        }
    }

    private val rule = "─".repeat(30)

    private fun readyScreen(
        footer: List<String> = listOf("  ⏵⏵ manual mode on"),
        above: List<String> = listOf("", "some output"),
    ) = above + listOf(rule, "❯ ", rule) + footer + List(5) { "" }

    private fun state(
        screen: List<String>,
        title: String = "✳ Topic",
        bracketedPaste: Boolean = true,
        ended: Boolean = false,
    ) = claudeState(title, bracketedPaste, ended, screen)

    @Test
    fun `a prompt box with a footer is READY`() {
        assertEquals(ClaudeState.READY, state(readyScreen()))
    }

    @Test
    fun `ended wins over everything`() {
        assertEquals(ClaudeState.ENDED, state(readyScreen(), ended = true))
        assertEquals(ClaudeState.ENDED, state(emptyList(), title = "", bracketedPaste = false, ended = true))
    }

    @Test
    fun `without bracketed paste the session is STARTING`() {
        assertEquals(ClaudeState.STARTING, state(readyScreen(), bracketedPaste = false))
    }

    @Test
    fun `a title without glyph is STARTING`() {
        assertEquals(ClaudeState.STARTING, state(readyScreen(), title = "Claude Code"))
        assertEquals(ClaudeState.STARTING, state(readyScreen(), title = ""))
    }

    @Test
    fun `a spinner glyph in the title is BUSY`() {
        assertEquals(ClaudeState.BUSY, state(readyScreen(), title = "◐ Working"))
    }

    @Test
    fun `a single rule is a DIALOG`() {
        assertEquals(ClaudeState.DIALOG, state(listOf("out", rule, "❯ ", "footer")))
    }

    @ParameterizedTest(name = "{0} footer lines -> {1}")
    @MethodSource("footerCounts")
    fun `one or two footer lines after the lower rule are READY, any other count a DIALOG`(
        footerLines: Int,
        expected: ClaudeState,
    ) {
        assertEquals(expected, state(readyScreen(footer = List(footerLines) { "footer $it" })))
    }

    @Test
    fun `trailing spaces and blank lines are ignored`() {
        val screen = listOf("$rule  ", "❯ ", "$rule  ", "footer   ", "   ", "")
        assertEquals(ClaudeState.READY, state(screen))
    }

    @Test
    fun `blank lines after the lower rule are no footer`() {
        assertEquals(ClaudeState.DIALOG, state(listOf(rule, "❯ ", rule, "   ", "")))
    }

    @Test
    fun `an indented arrow is a dialog selection, not the prompt`() {
        assertEquals(ClaudeState.DIALOG, state(listOf(rule, "  ❯ 1. Yes", rule, "footer")))
    }

    @Test
    fun `an arrow line that is not right under the upper rule is a DIALOG`() {
        assertEquals(ClaudeState.DIALOG, state(listOf(rule, "text", "❯ ", rule, "footer")))
        assertEquals(ClaudeState.DIALOG, state(listOf(rule, "x", rule, "footer")))
    }

    @Test
    fun `a box with no line between the rules is a DIALOG`() {
        assertEquals(ClaudeState.DIALOG, state(listOf("out", rule, rule, "footer")))
    }

    @Test
    fun `a dialog hint after the lower rule is a DIALOG`() {
        for (hint in listOf("Enter to select", "Esc to cancel", "Enter to confirm", "Esc to save", "Tab to amend")) {
            assertEquals(ClaudeState.DIALOG, state(readyScreen(footer = listOf("  $hint · more"))), hint)
        }
    }

    @Test
    fun `a dialog hint above the lower rule does not matter`() {
        assertEquals(ClaudeState.READY, state(readyScreen(above = listOf("Esc to cancel"))))
    }

    @Test
    fun `a dialog hint typed in the prompt box is still READY`() {
        assertEquals(ClaudeState.READY, state(listOf(rule, "❯ press Esc to cancel", rule, "footer")))
    }

    @Test
    fun `dashed rules do not count`() {
        val dashed = "╌".repeat(30)
        assertEquals(ClaudeState.DIALOG, state(listOf(dashed, "❯ ", dashed, "footer")))
        assertEquals(ClaudeState.DIALOG, state(listOf(rule, "❯ ", dashed, "footer")))
    }

    @Test
    fun `a short rule does not count`() {
        val short = "─".repeat(19)
        assertEquals(ClaudeState.DIALOG, state(listOf(short, "❯ ", short, "footer")))
        assertEquals(ClaudeState.READY, state(listOf("─".repeat(20), "❯ ", "─".repeat(20), "footer")))
    }

    @Test
    fun `a rule with other characters on its line does not count`() {
        assertEquals(ClaudeState.DIALOG, state(listOf(rule, "❯ ", "$rule x", "footer")))
        assertEquals(ClaudeState.DIALOG, state(listOf("x $rule", "❯ ", rule, "footer")))
    }

    @Test
    fun `an echoed prompt line elsewhere does not make it READY`() {
        val screen = listOf("❯ earlier question", "answer", rule, "Do you want to proceed?", "❯ 1. Yes", rule, "footer")
        assertEquals(ClaudeState.DIALOG, state(screen))
    }

    @Test
    fun `only the last two rules count`() {
        assertEquals(ClaudeState.READY, state(listOf(rule, "old", rule, "stuff", rule, "❯ ", rule, "footer")))
    }

    companion object {
        private val RECORDED: Map<String, List<Pair<String, ClaudeState>>> =
            mapOf(
                "c1-lifecycle" to
                    listOf(
                        "startup 0.15s" to ClaudeState.STARTING,
                        "startup 0.45s" to ClaudeState.READY,
                        "idle title seen ok=True" to ClaudeState.READY,
                        "idle +3s" to ClaudeState.READY,
                        "busy +2s" to ClaudeState.BUSY,
                        "busy +6s" to ClaudeState.BUSY,
                        "busy +10s" to ClaudeState.READY,
                        "ZEBRA shown ok=True" to ClaudeState.READY,
                        "+1.5s" to ClaudeState.READY,
                        "idle again +4.5s" to ClaudeState.READY,
                        "after /exit 0.5s" to ClaudeState.STARTING,
                        "after /exit 3.5s" to ClaudeState.STARTING,
                    ),
                "c2a-permission" to
                    listOf(
                        "idle before prompt" to ClaudeState.READY,
                        "dialog shown ok=True" to ClaudeState.DIALOG,
                        "dialog +2s" to ClaudeState.DIALOG,
                        "after paste (no Enter)" to ClaudeState.DIALOG,
                        "after paste +2s" to ClaudeState.DIALOG,
                        "after Escape" to ClaudeState.READY,
                        "after Escape +2s" to ClaudeState.READY,
                    ),
                "c2a-permission-classic" to
                    listOf(
                        "idle before prompt" to ClaudeState.READY,
                        "dialog shown ok=True" to ClaudeState.DIALOG,
                        "dialog +2s" to ClaudeState.DIALOG,
                        "after paste (no Enter)" to ClaudeState.DIALOG,
                        "after paste +2s" to ClaudeState.DIALOG,
                        "after Escape" to ClaudeState.READY,
                        "after Escape +2s" to ClaudeState.READY,
                    ),
                "c2b-askuserquestion" to
                    listOf(
                        "idle before prompt" to ClaudeState.READY,
                        "dialog shown ok=True" to ClaudeState.DIALOG,
                        "dialog +2s" to ClaudeState.DIALOG,
                        "after paste (no Enter)" to ClaudeState.DIALOG,
                        "after paste +2s" to ClaudeState.DIALOG,
                        "after Escape" to ClaudeState.READY,
                        "after Escape +2s" to ClaudeState.READY,
                    ),
                "c2c-model" to
                    listOf(
                        "idle before prompt" to ClaudeState.READY,
                        "dialog shown ok=True" to ClaudeState.DIALOG,
                        "dialog +2s" to ClaudeState.DIALOG,
                        "after paste (no Enter)" to ClaudeState.DIALOG,
                        "after paste +2s" to ClaudeState.DIALOG,
                        "after Escape" to ClaudeState.READY,
                        "after Escape +2s" to ClaudeState.READY,
                    ),
                "c3b-paste-40lines" to
                    listOf(
                        "idle before paste" to ClaudeState.READY,
                        "immediately after write" to ClaudeState.READY,
                        "paste shown" to ClaudeState.READY,
                        "paste +3s" to ClaudeState.READY,
                    ),
                "c4-paste-busy" to
                    listOf(
                        "idle before prompt" to ClaudeState.READY,
                        "busy before paste (title spinner)" to ClaudeState.BUSY,
                        "busy, 1s after paste" to ClaudeState.BUSY,
                        "busy, 3s after paste" to ClaudeState.BUSY,
                        "ZEBRA shown ok=True" to ClaudeState.READY,
                        "idle again +3s (is the paste still in the box?)" to ClaudeState.READY,
                    ),
                "c6a-paste-at-0.05s" to
                    listOf(
                        "0.2s after paste" to ClaudeState.READY,
                        "idle +2s" to ClaudeState.READY,
                        "idle +5s" to ClaudeState.READY,
                    ),
            )

        @JvmStatic
        fun footerCounts(): List<Arguments> =
            listOf(0 to ClaudeState.DIALOG, 1 to ClaudeState.READY, 2 to ClaudeState.READY, 3 to ClaudeState.DIALOG)
                .map { (count, state) -> Arguments.of(count, state) }

        @JvmStatic
        fun recordedDumps(): List<Arguments> =
            RECORDED.flatMap { (file, rows) -> rows.map { (label, state) -> Arguments.of(file, label, state) } }
    }
}
