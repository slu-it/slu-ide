package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.markupediting.applied
import dev.sluide.editors.markupediting.case
import dev.sluide.editors.markupediting.parseMarked
import javafx.scene.control.IndexRange
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.assertEquals

internal class AsciidocListKeysTest {
    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("enter")
    fun `Enter continues the item or ends the list`(
        input: String,
        expected: String,
    ) {
        val (text, selection) = parseMarked(input)
        val change = AsciidocListKeys.enter(text, selection)
        assertEquals(expected, change?.let { applied(text, it) } ?: "null", "for: $input")
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("tab")
    fun `Tab moves the items one level deeper`(
        input: String,
        expected: String,
    ) = indented(input, expected, outdent = false)

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("shiftTab")
    fun `Shift+Tab moves the items one level shallower`(
        input: String,
        expected: String,
    ) = indented(input, expected, outdent = true)

    private fun indented(
        input: String,
        expected: String,
        outdent: Boolean,
    ) {
        val (text, selection) = parseMarked(input)
        val change = AsciidocListKeys.tab(text, selection, outdent)
        assertEquals(expected, change?.let { applied(text, it) } ?: "null", "for: $input")
    }

    @Test
    fun `Enter in an item changes only what it inserts`() {
        assertEquals(1, AsciidocListKeys.enter("* a\n* b", IndexRange(3, 3))!!.edits.size)
    }

    companion object {
        @JvmStatic
        fun enter(): Stream<Arguments> =
            Stream.of(
                case("* a‸", "* a\n* ‸"),
                case("** a‸", "** a\n** ‸"),
                case("***** a‸", "***** a\n***** ‸"),
                case("- a‸", "- a\n- ‸"),
                case(". a‸", ". a\n. ‸"),
                case("... a‸", "... a\n... ‸"),
                case("1. a‸", "1. a\n2. ‸"),
                case("9. a‸", "9. a\n10. ‸"),
                case("1. a‸\n2. b", "1. a\n2. ‸\n2. b"),
                case("*   a‸", "*   a\n*   ‸"),
                case("  * a‸", "  * a\n  * ‸"),
                case("\t* a‸", "\t* a\n\t* ‸"),
                case("* foo‸bar", "* foo\n* ‸bar"),
                case("* a ‸", "* a \n* ‸"),
                case("* 日本‸", "* 日本\n* ‸"),
                case("* a‸\nx", "* a\n* ‸\nx"),
                // checklists
                case("* [ ] a‸", "* [ ] a\n* [ ] ‸"),
                case("* [x] a‸", "* [x] a\n* [ ] ‸"),
                case("* [*] a‸", "* [*] a\n* [ ] ‸"),
                case("- [x] a‸", "- [x] a\n- [ ] ‸"),
                case("** [x] a‸", "** [x] a\n** [ ] ‸"),
                case("* [x]a‸", "* [x]a\n* ‸"),
                case(". [x] a‸", ". [x] a\n. ‸"),
                case("1. [x] a‸", "1. [x] a\n2. ‸"),
                // an empty item ends the list
                case("* a\n* ‸", "* a\n‸"),
                case("* ‸", "‸"),
                case("** ‸", "‸"),
                case("- ‸", "‸"),
                case(". ‸", "‸"),
                case("1. ‸", "‸"),
                case("  * ‸", "‸"),
                case("* [ ] ‸", "‸"),
                case("* [ ]‸", "‸"),
                case("* [x] ‸", "‸"),
                case("* ‸\n* b", "‸\n* b"),
                case("*  ‸", "‸"),
                // not the editor's Enter
                case("‸* a", "null"),
                case("*‸ a", "null"),
                case("* ‸a", "null"),
                case("*‸ ", "null"),
                case("-‸ ", "null"),
                case("x\n‸* a", "null"),
                case("x\n*‸ a", "null"),
                case("x\n* a‸", "x\n* a\n* ‸"),
                case("* a⟨b⟩c", "null"),
                case("1.‸ a", "null"),
                case("* [ ‸] a", "null"),
                case("* [ ]‸ a", "null"),
                case("plain‸", "null"),
                case("‸", "null"),
                case("a\n‸", "null"),
                case("****‸", "null"),
                case("**** a‸", "**** a\n**** ‸"),
                case("****** a‸", "null"),
                case("-- a‸", "null"),
                case("*a‸", "null"),
                case("1.a‸", "null"),
                case("a. a‸", "null"),
                case("== a‸", "null"),
                case("⟨* a⟩", "null"),
                case("* ⟨a⟩", "null"),
                // verbatim blocks
                case("----\n* a‸\n----", "null"),
                case("....\n* a‸\n....", "null"),
                case("++++\n* a‸\n++++", "null"),
                case("////\n* a‸\n////", "null"),
                case("----\n* a‸", "null"),
                case("```yaml\n* a‸\n```", "null"),
                case("```\n* a‸\n```", "null"),
                case("````\n* a‸\n````", "````\n* a\n* ‸\n````"),
                case("----\nx\n----\n* a‸", "----\nx\n----\n* a\n* ‸"),
                case("====\n* a‸\n====", "====\n* a\n* ‸\n===="),
            )

        @JvmStatic
        fun tab(): Stream<Arguments> =
            Stream.of(
                case("* a\n* b‸", "* a\n** b‸"),
                case("** a\n** b‸", "** a\n*** b‸"),
                case("**** a\n**** b‸", "**** a\n***** b‸"),
                case(". a\n. b‸", ". a\n.. b‸"),
                case("1. a\n2. b‸", "1. a\n.. b‸"),
                case("- a\n- b‸", "- a\n** b‸"),
                case("- a\n* b‸", "- a\n** b‸"),
                case("* a\n- b‸", "* a\n** b‸"),
                case("* a\n‸* b", "* a\n‸** b"),
                case("* a\n* b‸\n* c", "* a\n** b‸\n* c"),
                case("* a\n* [x] b‸", "* a\n** [x] b‸"),
                case("* a\n*   b‸", "* a\n**   b‸"),
                case("* a\n  * b‸", "* a\n  ** b‸"),
                case("* a\n\t* b‸", "* a\n\t** b‸"),
                case("* a\n* 日本‸", "* a\n** 日本‸"),
                // a subtree moves along
                case("* a\n* b‸\n** c\n*** d\n* e", "* a\n** b‸\n*** c\n**** d\n* e"),
                case("* a\n* b‸\n  text\n** c\n* e", "* a\n** b‸\n  text\n*** c\n* e"),
                case("* a\n* b‸\n+\n----\n** x\n----\n** c", "* a\n** b‸\n+\n----\n** x\n----\n*** c"),
                case("* a\n* b‸\n\n** c\n\n* e", "* a\n** b‸\n\n*** c\n\n* e"),
                case("* a\n* b‸\n\npara\n\n** c", "* a\n** b‸\n\npara\n\n** c"),
                // several items
                case("* a\n⟨* b\n* c⟩", "* a\n⟨** b\n** c⟩"),
                case("* a\n⟨* b\n** c⟩", "* a\n⟨** b\n*** c⟩"),
                case("* a\n⟨* b\n** c\n* d⟩", "* a\n⟨** b\n*** c\n** d⟩"),
                case("* a\n⟨* b\ntext\n* c⟩", "* a\n⟨** b\ntext\n** c⟩"),
                // only one level deeper than the item above
                case("* a\n** b\n** c‸", "* a\n** b\n*** c‸"),
                case("* a\n** b\n* c‸", "* a\n** b\n** c‸"),
                case("* a‸", "* a‸"),
                case("* a\n** b‸", "* a\n** b‸"),
                case("* a\n\n\n* b‸", "* a\n\n\n** b‸"),
                case("text\n\n* b‸", "text\n\n* b‸"),
                case("* a\n\ntext\n\n* b‸", "* a\n\ntext\n\n* b‸"),
                case("* a\ntext\n* b‸", "* a\ntext\n** b‸"),
                case("* a\ntext\n\n* b‸", "* a\ntext\n\n** b‸"),
                case("* a\n* b‸\n\n\n** c", "* a\n** b‸\n\n\n*** c"),
                case("* a\n  text\n* b‸", "* a\n  text\n** b‸"),
                case("* a\n\n----\n\ncode\n----\n* b‸", "* a\n\n----\n\ncode\n----\n* b‸"),
                case("* a\n----\ncode\n----\n* b‸", "* a\n----\ncode\n----\n* b‸"),
                case("* a\n\n  literal\n* b‸", "* a\n\n  literal\n** b‸"),
                case("* a\n* b‸\n\n  literal\n** c", "* a\n** b‸\n\n  literal\n*** c"),
                case("* a\n* b‸\n----\nx\n----\n** c", "* a\n** b‸\n----\nx\n----\n** c"),
                case("====\n* a‸\n====", "====\n* a‸\n===="),
                case("* a\n* b‸\n+\n====\n** c", "* a\n** b‸\n+\n====\n** c"),
                case("* a\n* b‸\n+\n----\n** c", "* a\n** b‸\n+\n----\n** c"),
                case("* x\n+\n====\n* a‸", "* x\n+\n====\n* a‸"),
                case("* z\n** x\n* b‸\n+\n====\n** c", "* z\n** x\n** b‸\n+\n====\n** c"),
                case("====\n* x\n====\n* b‸", "====\n* x\n====\n* b‸"),
                case("* a\n* b‸\n+\n====\n--\n====\n** c", "* a\n** b‸\n+\n====\n--\n====\n*** c"),
                case("* a\n* b‸\n+\n----  \ncode\n----\n** c", "* a\n** b‸\n+\n----  \ncode\n----\n*** c"),
                case(
                    "====\n* x\n* a‸\n+\n----\n====\n----\n** c\n====",
                    "====\n* x\n** a‸\n+\n----\n====\n----\n*** c\n====",
                ),
                case(
                    "====\n* x\n* a‸\n+\n....\n====\n....\n** c\n====",
                    "====\n* x\n** a‸\n+\n....\n====\n....\n*** c\n====",
                ),
                case(
                    "====\n* x\n* a‸\n+\n++++\n====\n++++\n** c\n====",
                    "====\n* x\n** a‸\n+\n++++\n====\n++++\n*** c\n====",
                ),
                case(
                    "====\n* x\n* a‸\n+\n////\n====\n////\n** c\n====",
                    "====\n* x\n** a‸\n+\n////\n====\n////\n*** c\n====",
                ),
                case("* a\n* b\n+\n--\ntext\n--\n* c‸", "* a\n* b\n+\n--\ntext\n--\n** c‸"),
                case("* x\n* a‸\n+\n====\ny\n====\n** c", "* x\n** a‸\n+\n====\ny\n====\n*** c"),
                case("* x\n* a‸\n+\n====\n** y\n====\n** c", "* x\n** a‸\n+\n====\n** y\n====\n*** c"),
                case("====\n* x\n* a‸\n====\n** c", "====\n* x\n** a‸\n====\n** c"),
                case("* a\n+\n====\n* x\n====\n* b‸", "* a\n+\n====\n* x\n====\n** b‸"),
                case("* a\n+\n====\n+\n--\nz\n--\n====\n* b‸", "* a\n+\n====\n+\n--\nz\n--\n====\n** b‸"),
                case("* a\n* b‸\n\n----\ncode\n----\n** c", "* a\n** b‸\n\n----\ncode\n----\n** c"),
                case("* a\n* b‸\n+\n----\n\ncode\n----\n** c", "* a\n** b‸\n+\n----\n\ncode\n----\n*** c"),
                case("* a\n\n----\ncode\n----\n* b‸", "* a\n\n----\ncode\n----\n* b‸"),
                case("* a\n+\n----\n\ncode\n----\n* b‸", "* a\n+\n----\n\ncode\n----\n** b‸"),
                // the deepest level
                case("***** a\n***** b‸", "***** a\n***** b‸"),
                case("* a\n* b‸\n***** c", "* a\n* b‸\n***** c"),
                case("** a\n** b‸\n**** c", "** a\n*** b‸\n***** c"),
                // not items
                case("plain‸", "null"),
                case("‸", "null"),
                case("text\n\n‸more", "null"),
                case("----\n* a\n* b‸\n----", "null"),
                case("****‸", "null"),
                case("== a‸", "null"),
            )

        @JvmStatic
        fun shiftTab(): Stream<Arguments> =
            Stream.of(
                case("* a\n** b‸", "* a\n* b‸"),
                case("* a\n*** b‸", "* a\n** b‸"),
                case("***** a‸", "**** a‸"),
                case(". a\n.. b‸", ". a\n. b‸"),
                case("1. a\n.. b‸", "1. a\n2. b‸"),
                case("1. a\n.. b‸\n.. c", "1. a\n2. b‸\n.. c"),
                case("1. a\n⟨.. b\n.. c⟩", "1. a\n⟨2. b\n3. c⟩"),
                case("- a\n** b‸", "- a\n- b‸"),
                case("* a\n** b\n* c\n** d‸", "* a\n** b\n* c\n* d‸"),
                case("- a\n* b\n** c‸", "- a\n* b\n* c‸"),
                case("* a\n** b‸\n*** c", "* a\n* b‸\n** c"),
                case("* a\n** x\n*** y\n** b‸", "* a\n** x\n*** y\n* b‸"),
                case("- a\n** x\n*** y\n** b‸", "- a\n** x\n*** y\n- b‸"),
                case("** a‸", "* a‸"),
                case(".. a‸", ". a‸"),
                case("* a\n\n  literal\n** b‸", "* a\n\n  literal\n* b‸"),
                case("* a\n** [ ] b‸", "* a\n* [ ] b‸"),
                case("* a\n  ** b‸", "* a\n  * b‸"),
                case("* a\n** b‸\n*** c\n*** d\n** e", "* a\n* b‸\n** c\n** d\n** e"),
                case("* a\n** b‸\n  text\n*** c\n* e", "* a\n* b‸\n  text\n** c\n* e"),
                case("* a\n⟨** b\n** c⟩", "* a\n⟨* b\n* c⟩"),
                case("* a\n⟨** b\n*** c⟩", "* a\n⟨* b\n** c⟩"),
                case("* a\n⟨** b\n*** c\n** d⟩", "* a\n⟨* b\n** c\n* d⟩"),
                // the first level stays
                case("* a‸", "* a‸"),
                case(". a‸", ". a‸"),
                case("- a‸", "- a‸"),
                case("1. a‸", "1. a‸"),
                case("⟨* a\n** b⟩", "⟨* a\n* b⟩"),
                // not items
                case("plain‸", "null"),
                case("‸", "null"),
                case("----\n** a‸\n----", "null"),
                case("****‸", "null"),
            )
    }
}
