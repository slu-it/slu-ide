package dev.sluide.pythontests

import org.junit.jupiter.api.Timeout
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

class PythonLexingTest {
    @ParameterizedTest
    @ValueSource(
        strings = ["", "r", "R", "b", "B", "u", "f", "F", "br", "Br", "rb", "rB", "fr", "rf", "t", "tr", "rt"],
    )
    fun `what is in a string is no code`(prefix: String) {
        val quotes = listOf("\"\"\"", "'''")
        val strings =
            quotes.joinToString("\n") { "x = $prefix$it\ndef test_in_$prefix(): pass\n\\$it\n\"# (\"\n$it" } +
                "\ny = $prefix'def test_b(): (' + $prefix\"\\\" ( # \"\nz = $prefix'a \\\ndef test_c(): pass'\n"

        assertEquals(listOf("TEST test_a"), found("${strings}def test_a(): pass"))
    }

    @Test
    fun `comments hide what follows them`() {
        val runnables =
            found(
                """
                # def test_a(): pass
                x = 1  # ''' (
                def test_b(): pass
                """,
            )

        assertEquals(listOf("TEST test_b"), runnables)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "f\"{d[\"a\"]}\"",
            "f\"{x.split(\"(\")}\"",
            "f'{x.replace('#', '(')}'",
            "f\"{a:{b}}{{({c!r:>10}}}\"",
            "f\"{a['x']:'^10}\"",
            "f\"{ {'a': (1, 2)}['a'] }\"",
            "f\"{x[1:2]}\"",
            "f\"{{\" + 'a'",
            "t\"{x('(')}\"",
            "f\"\"\"{x(\n  '(' # ) \"\"\"\n)}\"\"\"",
            "f\"{a(\"",
            "f'{",
            "t\"{x(\"(\")}\"",
            "\"\"\"\"\"x\"\"\"",
            "\"\"\"{'\"\"\"",
            "f\"\"\"{x}'\"\"\"",
            "f\"\"\"{{'\"\"\"",
            "f\"\"\"{a}\n{b}\"\"\"",
            "f\"\"\"{x('''\n\"\"\"''')}\"\"\"",
            "f\"{x[1:len(\"(\")]}\"",
            "f\"{ {1: 2}[x(\"(\")] }\"",
            "f\"{x(a[0], b, {c}, \":\", \"(\")}\"",
            "f\"\"\"{a[0]:'^5}\"\"\"",
            "\"\"\"\"\"(\"\"\"",
            "f\"{x(\"\"\"\"\"(\"\"\")}\"",
            "f\"\"\"{x('}', '\"\"\"(')}\"\"\"",
            "''",
            "f'''{\"}\" + \"'''(\"}'''",
            "\"\"\"\"(\"\"\"",
            "f\"{x(\"\"\"\"(\"\"\")}\"",
            "f\"\"\"{'}' + '\"\"\"('}\"\"\"",
            "f\"\"\"{x['']}\"\"\"",
        ],
    )
    fun `the expressions of an f-string do not end it`(string: String) {
        assertEquals(listOf("TEST test_a"), found("x = $string\ndef test_a(): pass"))
    }

    /** Each is valid Python: a bracket left open by a misread string would hide what follows. */
    @ParameterizedTest
    @ValueSource(
        strings = [
            "rf\"\\{{\"",
            "f\"\\{{\"",
            "t\"\\}}\"",
            "rf\"\\{d[\"(\"]}\"",
            "f\"\\N{BULLET} {x}\"",
            "rf\"\\N{f('}')}\"",
            "f\"{\n    x\n}\"",
            "[f'{\n  y\n}']",
            "f\"{f'{\"it's\"}'}\"",
            "f\"{f'{x.replace(\"'\", \"\")}'}\"",
            "f\"{f'{\"}\"}'}\"",
            "f\"{RF'{\"'\"}'}\"",
            "f\"{f'{d[\"it's\"]}'}\"",
            "f\"{f\"{f\"{1}\"}\"}\"",
            "rf\"\\N{'\"'}\"",
            "f\"\\\"(\"",
            "t\"{'\"('}\"",
            "f\"{d[1:len(\"(\")]}\"",
            "f\"{x} (it's)\"",
            "f\"{x if'{'else y}\"",
        ],
    )
    fun `every valid f-string leaves the brackets around it balanced`(string: String) {
        // Only the main block shows a bracket left open: a def would end it.
        assertEquals(listOf("MAIN"), found("x = [g($string)]\nif __name__ == '__main__': pass"))
    }

    @Test
    fun `f-strings are read as such twenty deep, and as plain strings below that`() {
        // The innermost one holds its own quote, which only an f-string can.
        fun nested(around: Int) =
            "x = [" + "f\"{".repeat(around) + "f\"{\"(\"}\"" + "}\"".repeat(around) +
                "]\nif __name__ == '__main__': pass"

        assertEquals(listOf("MAIN"), found(nested(19)))
        assertEquals(emptyList(), found(nested(20)))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "foo(",
            "x = [1, 2",
            "x = {",
            "x = f\"{",
            "x = f\"{a(",
            "x = f\"{f'{",
        ],
    )
    fun `a def or class at the start of a line ends an unclosed bracket`(open: String) {
        val text = "$open\ndef test_a(): pass\n$open\n  async  def test_b(): pass\n$open\nclass\tTestC: pass"

        assertEquals(listOf("TEST test_a", "TEST test_b", "CLASS TestC"), found(text))
        // Not through found(): trimIndent() would make the line ends plain ones again.
        val windows = scanPython(text.replace("\n", "\r\n"), PytestNames.DEFAULTS)
        assertEquals(listOf("TEST test_a", "TEST test_b", "CLASS TestC"), windows.map(::label))
    }

    @Test
    fun `what only starts like a def or class stays inside its bracket`() {
        val text = "x = foo(\ndefault, classes, async_def,\nasync for_ in y) if __name__ == '__main__' else 0\n"

        assertEquals(emptyList(), found("if x == (\ndefine):\n    pass\n"))
        assertEquals(listOf("TEST test_a"), found(text + "def test_a(): pass"))
        assertEquals(emptyList(), found("foo(\nabc #def\nif __name__ == '__main__': 1)"))
        assertEquals(emptyList(), found("foo(\nasync for x in y\nif __name__ == '__main__': 1)"))
        // A closing bracket too many opens nothing.
        assertEquals(listOf("MAIN"), found("x = a)]\nif __name__ == '__main__': pass"))
        // The statement goes on: its second line opens no main block.
        assertEquals(emptyList(), found("foo(\nclasses,\nif __name__ == '__main__': 1)"))
    }

    @Test
    fun `lines joined by a backslash or by brackets are one`() {
        val runnables =
            found(
                "x = 1 + \\\ndef test_a(): pass\ny = [\nif __name__ == '__main__':\n]\nz = {(\n)\n" +
                    "if __name__ == '__main__':\n}\ndef \\\n    test_d(): pass\nif x:\n    a = 1 \\\n\n    def test_e(): pass",
            )

        assertEquals(listOf("TEST test_d", "TEST test_e"), runnables)
    }

    @Test
    fun `a tab reaches the next multiple of eight`() {
        val runnables =
            found(
                "class TestA:\n\tdef test_a(self): pass\n        def test_b(self): pass\n  \tdef test_c(self): pass\n" +
                    "class TestB:\n    def test_d(self):\n\tdef test_e(self): pass\n",
            )

        assertEquals(
            listOf(
                "CLASS TestA",
                "TEST TestA.test_a",
                "TEST TestA.test_b",
                "TEST TestA.test_c",
                "CLASS TestB",
                "TEST TestB.test_d",
            ),
            runnables,
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["\r\n", "\r", "\n"])
    fun `every kind of line break counts one line, and a byte order mark none`(eol: String) {
        val text =
            listOf("\uFEFFif x:", "    a = 1 \\", "    b", "class TestA:", "    def test_a(self):", "        pass")

        assertEquals(
            listOf(3 to 3..5, 4 to 4..5),
            scanPython(text.joinToString(eol), PytestNames.DEFAULTS).map { it.nameLine to it.lines },
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["\r\n", "\r", "\n"])
    fun `a line break also ends a comment and an unclosed string, and is counted inside a string`(eol: String) {
        val text =
            listOf("x = 1 \\ y  # c", "def \\", "  test_a(): pass", "y = 'a\\", "b'", "z = 'open", "def test_b(): pass")

        assertEquals(
            listOf(2, 6),
            scanPython(text.joinToString(eol), PytestNames.DEFAULTS).map { it.nameLine },
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "\uFEFFdef test_a(): pass",
            "def test_a(): pass\n  ",
            "def test_a(): pass # c",
            ")\ndef test_a(): pass",
            "x = -(\nif __name__ == \"__main__\":\n)\ndef test_a(): pass",
            "\"@\"\ndef test_a(): pass",
            "f(\nif __name__ == \"__main__\":\n)\ndef test_a(): pass",
        ],
    )
    fun `the ends of a text and lone characters are no trouble`(text: String) {
        val found = scanPython(text, PytestNames.DEFAULTS)

        assertEquals(listOf("test_a"), found.map { it.names.single() })
        assertEquals(found.single().nameLine..found.single().nameLine, found.single().lines)
    }

    @Test
    fun `a form feed starts the indent over`() {
        assertEquals(listOf("TEST test_a"), found("if x:\n    pass\n    \u000cdef test_a(): pass"))
    }

    @Test
    fun `names with other letters`() {
        assertEquals(listOf("TEST test_größe", "TEST test_𝑥"), found("def test_größe(): pass\ndef test_𝑥(): pass"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "if (x",
            "x = '''\ndef test_b(): pass",
            "x = \"\"\"",
            "x = 'abc\n",
            "x = (\n",
            "x = [{(\nif x:",
            "x = f\"{",
            "x = '\\",
            "x = \\",
            "def",
            "async",
            "r",
            "async def",
            "class",
            "class TestB(",
            "class TestB[",
            "if __name__ ==",
            "if (",
            "if ():",
            "@",
            ")]}\ny = 1",
            "\u0000\u0001 \u0000def",
            "\t \t\u000c",
        ],
    )
    fun `text that is no Python does not throw`(tail: String) {
        assertEquals("TEST test_a", found("def test_a(): pass\n$tail").first())
    }

    @Test
    @Timeout(20, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `deep nesting neither throws nor hangs`() {
        val brackets = "x = " + "(".repeat(10_000) + ")".repeat(10_000) + "\ndef test_a(): pass"
        val classes = (0 until 3_000).joinToString("\n") { " ".repeat(it) + "class TestC:" }
        val strings = "x = " + "f'{".repeat(10_000) + "\ndef test_a(): pass"

        assertEquals(listOf("TEST test_a"), found(brackets))
        assertEquals(listOf("TEST test_a"), found(strings))
        // Python itself refuses more than 100 levels of indentation.
        assertEquals(100, scanPython(classes, PytestNames.DEFAULTS).size)
    }

    @Test
    @Timeout(20, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `conditions in thousands of parentheses stay fast`() {
        val line = "if " + "(".repeat(4_990) + "x" + ")".repeat(4_990) + ":pass\n"

        assertEquals(1, scanPython(line.repeat(400) + "def test_a(): pass", PytestNames.DEFAULTS).size)
    }

    @Test
    @Timeout(20, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `many long patterns against long names stay fast`() {
        val patterns = List(100) { "*" + "a".repeat(997) + "b" + ('A' + it % 26) }
        val names = PytestNames(listOf("x"), listOf("Test"), patterns)
        val text = (0 until 200).joinToString("\n") { "def " + "a".repeat(5_000) + "$it(): pass" }

        assertEquals(emptyList(), scanPython(text, names))
    }

    @Test
    @Timeout(20, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `a large text is scanned in reasonable time`() {
        val block = "class TestA%d(Base):\n    def test_a(self):\n        x = f'{self.x[\"a\"]}'  # c\n"
        val text = (0 until 60_000).joinToString("") { block.format(it) }
        val oneLine = "x = [" + "1, ".repeat(1_700_000) + "]\ndef test_a(): pass"

        assertEquals(120_000, scanPython(text, PytestNames.DEFAULTS).size)
        assertEquals(1, scanPython(oneLine, PytestNames.DEFAULTS).size)
    }
}
