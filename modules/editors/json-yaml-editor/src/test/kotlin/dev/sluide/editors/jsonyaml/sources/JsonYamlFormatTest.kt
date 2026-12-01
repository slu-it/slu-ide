package dev.sluide.editors.jsonyaml.sources

import dev.sluide.editors.intelligence.FormatAction
import dev.sluide.editors.intelligence.FormatRequest
import dev.sluide.editors.intelligence.FormatResult
import dev.sluide.editors.intelligence.FormatSource
import dev.sluide.jsonyaml.FormatIndent
import dev.sluide.jsonyaml.FormatOutcome
import dev.sluide.jsonyaml.FormatScope
import dev.sluide.textediting.IndentStyle
import javafx.scene.control.IndexRange
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JsonYamlFormatTest {
    private val spaces = IndentStyle(useTabs = false, size = 2)

    private fun run(
        source: FormatSource,
        name: String,
        action: FormatAction,
        text: String,
        indent: IndentStyle = spaces,
        selection: IndexRange? = null,
    ): FormatResult? = source.format(Path.of(name), action, FormatRequest(text, selection, 0, indent)) { false }

    /** The text after applying a [FormatResult.Changed] to [text]. */
    private fun applied(
        text: String,
        result: FormatResult?,
    ): String {
        val changed = assertIs<FormatResult.Changed>(result)
        return text.substring(0, changed.start) + changed.text + text.substring(changed.end)
    }

    @Test
    fun `JSON indents with tabs or spaces as the editor does`() {
        assertEquals(FormatIndent(true, 4), jsonIndentOf(IndentStyle(useTabs = true, size = 4)))
        assertEquals(FormatIndent(false, 3), jsonIndentOf(IndentStyle(useTabs = false, size = 3)))
    }

    @Test
    fun `YAML always indents with spaces, a tab style gets its tab width`() {
        assertEquals(FormatIndent(false, 2), yamlIndentOf(IndentStyle(useTabs = true, size = 4, tabWidth = 2)))
        assertEquals(FormatIndent(false, 3), yamlIndentOf(IndentStyle(useTabs = false, size = 3, tabWidth = 8)))
    }

    @Test
    fun `an editor selection becomes a scope and no selection none`() {
        assertEquals(FormatScope(2, 5), scopeOf(IndexRange(2, 5)))
        assertNull(scopeOf(null))
    }

    @Test
    fun `each outcome maps field for field and a cancelled run to null`() {
        assertEquals(FormatResult.Changed(1, 2, "x", 3), FormatOutcome.Changed(1, 2, "x", 3).toResult())
        assertEquals(FormatResult.Unchanged, FormatOutcome.Unchanged.toResult())
        assertEquals(FormatResult.Refused("bad"), FormatOutcome.Refused("bad").toResult())
        assertNull(null.toResult())
    }

    @Test
    fun `the JSON source offers reformat, minify and sort keys, the YAML source no minify`() {
        assertEquals(
            listOf(FormatAction.REFORMAT, FormatAction.MINIFY, FormatAction.SORT_KEYS),
            jsonFormatSource.actions,
        )
        assertEquals(listOf(FormatAction.REFORMAT, FormatAction.SORT_KEYS), yamlFormatSource.actions)
    }

    @Test
    fun `a json file reformats with the editor's indent`() {
        val text = "{\"a\":1}"

        assertEquals("{\n  \"a\": 1\n}", applied(text, run(jsonFormatSource, "a.json", FormatAction.REFORMAT, text)))
        assertEquals(
            "{\n\t\"a\": 1\n}",
            applied(
                text,
                run(jsonFormatSource, "a.json", FormatAction.REFORMAT, text, IndentStyle(useTabs = true, size = 4)),
            ),
        )
    }

    @Test
    fun `a jsonl file minifies per line`() {
        val text = "{ \"a\": 1 }\n{ \"b\": 2 }\n"

        assertEquals(
            "{\"a\":1}\n{\"b\":2}\n",
            applied(text, run(jsonFormatSource, "a.jsonl", FormatAction.MINIFY, text)),
        )
    }

    @Test
    fun `a jsonc file keeps its comments on reformat`() {
        val text = "{\"a\":1, // note\n\"b\":2}"

        val formatted = applied(text, run(jsonFormatSource, "a.jsonc", FormatAction.REFORMAT, text))

        assertTrue("// note" in formatted, formatted)
    }

    @Test
    fun `a json file refuses what a jsonc file accepts`() {
        val text = "{\"a\":1, // note\n\"b\":2}"

        assertIs<FormatResult.Refused>(run(jsonFormatSource, "a.json", FormatAction.REFORMAT, text))
    }

    @Test
    fun `sort keys sorts a json file`() {
        val text = "{\"b\":1,\"a\":2}"

        assertEquals("{\"a\":2,\"b\":1}", applied(text, run(jsonFormatSource, "a.json", FormatAction.SORT_KEYS, text)))
    }

    @Test
    fun `a yaml file reformats with spaces even for a tab style`() {
        val text = "a:\n    b: 1\n"

        val result = run(yamlFormatSource, "a.yaml", FormatAction.REFORMAT, text, IndentStyle(true, 4, 2))

        assertEquals("a:\n  b: 1\n", applied(text, result))
    }

    @Test
    fun `sort keys sorts a yaml file and moves the caret with its member`() {
        val text = "b: 1\na: 2\n"

        val result =
            yamlFormatSource.format(Path.of("a.yaml"), FormatAction.SORT_KEYS, FormatRequest(text, null, 5, spaces)) {
                false
            }

        assertEquals("a: 2\nb: 1\n", applied(text, result))
        assertEquals(0, assertIs<FormatResult.Changed>(result).caret)
    }

    @Test
    fun `the selection scopes the action`() {
        val text = "{\"x\":{\"b\":1,\"a\":2},\"z\":{\"d\":1,\"c\":2}}"
        val from = text.indexOf("{\"d")

        val result =
            run(jsonFormatSource, "a.json", FormatAction.SORT_KEYS, text, selection = IndexRange(from, from + 1))

        assertEquals("{\"x\":{\"b\":1,\"a\":2},\"z\":{\"c\":2,\"d\":1}}", applied(text, result))
    }

    @Test
    fun `a file without a JSON name is read as strict JSON`() {
        val text = "{\"a\":1, // note\n\"b\":2}"

        assertIs<FormatResult.Refused>(run(jsonFormatSource, "data", FormatAction.REFORMAT, text))
    }

    @Test
    fun `the caret of the request goes to the transform`() {
        val json = "{\"a\":1}"
        val yaml = "a:   1\n"

        val jsonResult =
            jsonFormatSource.format(Path.of("a.json"), FormatAction.REFORMAT, FormatRequest(json, null, 5, spaces)) {
                false
            }
        val yamlResult =
            yamlFormatSource.format(Path.of("a.yaml"), FormatAction.REFORMAT, FormatRequest(yaml, null, 5, spaces)) {
                false
            }

        assertEquals(applied(json, jsonResult).indexOf('1'), assertIs<FormatResult.Changed>(jsonResult).caret)
        assertEquals(applied(yaml, yamlResult).indexOf('1'), assertIs<FormatResult.Changed>(yamlResult).caret)
    }

    @Test
    fun `the selection scopes a YAML sort`() {
        val text = "x:\n  b: 1\n  a: 2\nz:\n  d: 1\n  c: 2\n"
        val from = text.indexOf("d: 1")

        val result =
            run(yamlFormatSource, "a.yaml", FormatAction.SORT_KEYS, text, selection = IndexRange(from, text.length - 1))

        assertEquals("x:\n  b: 1\n  a: 2\nz:\n  c: 2\n  d: 1\n", applied(text, result))
    }

    @Test
    fun `the refusal for an action YAML lacks names the action`() {
        val refused = assertIs<FormatResult.Refused>(run(yamlFormatSource, "a.yaml", FormatAction.MINIFY, "a: 1\n"))

        assertEquals("YAML has no Minify.", refused.message)
    }

    @Test
    fun `a cancelled run answers null`() {
        val request = FormatRequest("{\"a\":1}", null, 0, spaces)

        assertNull(jsonFormatSource.format(Path.of("a.json"), FormatAction.REFORMAT, request) { true })
        assertNull(yamlFormatSource.format(Path.of("a.yaml"), FormatAction.REFORMAT, request) { true })
    }
}
