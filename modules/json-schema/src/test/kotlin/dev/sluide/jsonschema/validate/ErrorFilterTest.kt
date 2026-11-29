package dev.sluide.jsonschema.validate

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

/** The filter rules on hand-made errors, where the library's output cannot be steered into the case. */
class ErrorFilterTest {
    private fun err(
        loc: String,
        eval: String,
        keyword: String,
        property: String? = null,
    ) = RawError(
        loc.split('/').filter { it.isNotEmpty() },
        eval.split('/').filter { it.isNotEmpty() },
        keyword,
        property,
        { "$keyword at $loc" },
        null,
        null,
    )

    private fun names(errors: List<RawError>) = errors.map { "${it.keyword}@/${it.loc.joinToString("/")}" }

    @ParameterizedTest(name = "{0} up to {1} is {2}")
    @MethodSource("steps")
    fun `how far into the instance an evaluation path went`(
        eval: String,
        upTo: Int,
        expected: Int,
    ) {
        assertEquals(expected, ErrorFilter.instanceSteps(eval.split('/'), upTo))
    }

    @ParameterizedTest(name = "{0} at {1} is {2}")
    @MethodSource("branches")
    fun `the branch number of an evaluation path, when there is one`(
        eval: String,
        position: Int,
        expected: Int?,
    ) {
        assertEquals(expected, ErrorFilter.branchAt(eval.split('/'), position))
    }

    @Test
    fun `a branch error whose path leads deeper than its location is no part of a group`() {
        // properties/a/anyOf/0: the group would be at /a, but the error is at the root
        val error = err("", "properties/a/anyOf/0/type", "type")

        assertEquals(listOf("type@/"), names(ErrorFilter.filter(listOf(error))))
    }

    @Test
    fun `a nested group is judged before the group around it`() {
        // outer b0: one error at /a/q. outer b1: an inner oneOf at /a whose branch 0 has two errors at depth 2 and
        // branch 1 one error at depth 2. Inner first: inner picks branch 1 (fewer), outer then sees b1 = 1 error at
        // depth 2 against b0 = 1 error at depth 2: a tie, one summary. Outer first, b1 would count all four.
        val errors =
            listOf(
                err("/a/q", "oneOf/0/properties/a/properties/q/type", "type"),
                err("/a", "oneOf/1/properties/a/oneOf", "oneOf"),
                err("/a/x", "oneOf/1/properties/a/oneOf/0/properties/x/type", "type"),
                err("/a/y", "oneOf/1/properties/a/oneOf/0/properties/y/type", "type"),
                err("/a/z", "oneOf/1/properties/a/oneOf/1/properties/z/type", "type"),
                err("", "oneOf", "oneOf"),
            )

        val kept = ErrorFilter.prune(errors)

        assertEquals(listOf("oneOf@/"), names(kept))
        assertTrue(kept.single().summary)
    }

    @Test
    fun `errors an inner group removed do not count for the group around it`() {
        val errors =
            listOf(
                err("/a/q", "oneOf/0/properties/a/properties/q/type", "type"),
                err("/a/x", "oneOf/1/properties/a/anyOf/0/properties/x/type", "type"),
                err("/a/y", "oneOf/1/properties/a/anyOf/0/properties/y/type", "type"),
                err("/a/z", "oneOf/1/properties/a/anyOf/1/properties/z/type", "type"),
                err("", "oneOf", "oneOf"),
            )

        assertEquals(listOf("oneOf@/"), names(ErrorFilter.prune(errors)))
    }

    @Test
    fun `a branch whose deepest error is last still counts as deep`() {
        val errors =
            listOf(
                err("/a", "anyOf/0/properties/a/type", "type"),
                err("/b/c/d", "anyOf/0/properties/b/properties/c/properties/d/type", "type"),
                err("/b", "anyOf/1/properties/b/type", "type"),
            )

        assertEquals(listOf("type@/a", "type@/b/c/d"), names(ErrorFilter.prune(errors)))
    }

    @Test
    fun `an unknown key counts one step deeper than its object, any other keyword with a property does not`() {
        val required = err("", "anyOf/0/required", "required", property = "a")
        val type = err("", "anyOf/1/type", "type")

        assertTrue(ErrorFilter.prune(listOf(required, type)).single().summary)

        val unknown = err("", "anyOf/0/additionalProperties", "additionalProperties", property = "k")
        assertEquals(listOf("additionalProperties@/"), names(ErrorFilter.prune(listOf(unknown, type))))
    }

    @Test
    fun `an unknown-key error without a key does not count deeper`() {
        val unknown = err("", "anyOf/0/additionalProperties", "additionalProperties")
        val type = err("", "anyOf/1/type", "type")

        assertTrue(ErrorFilter.prune(listOf(unknown, type)).single().summary)
    }

    @Test
    fun `a summary for an anyOf stands at the instance the evaluation path leads to`() {
        val errors =
            listOf(
                err("/p/0", "properties/p/items/anyOf/0/type", "type"),
                err("/p/0", "properties/p/items/anyOf/1/type", "type"),
            )

        val kept = ErrorFilter.prune(errors).single()

        assertEquals(listOf("p", "0"), kept.loc)
        assertEquals("anyOf", kept.keyword)
        assertEquals(listOf("properties", "p", "items", "anyOf"), kept.eval)
        assertTrue(kept.summary)
    }

    @Test
    fun `the summary made for an inner anyOf is an error of the branch around it, whatever the order of the errors`() {
        val errors =
            listOf(
                err("", "oneOf/1/required", "required", property = "b"),
                err("/a", "oneOf/0/properties/a/anyOf/0/type", "type"),
                err("/a", "oneOf/0/properties/a/anyOf/1/type", "type"),
                err("", "oneOf", "oneOf"),
            )

        val kept = ErrorFilter.prune(errors)

        assertEquals(listOf("anyOf@/a"), names(kept))
        assertTrue(kept.single().summary)
    }

    @Test
    fun `a oneOf with one branch keeps that branch's errors and drops its own`() {
        val errors = listOf(err("", "oneOf", "oneOf"), err("/a", "oneOf/0/properties/a/type", "type"))

        assertEquals(listOf("type@/a"), names(ErrorFilter.prune(errors)))
    }

    @Test
    fun `unevaluated errors go only for what has a plain error below it`() {
        val root = err("", "unevaluatedProperties", "unevaluatedProperties", property = "q")
        val inner = err("/o", "properties/o/unevaluatedProperties", "unevaluatedProperties", property = "r")

        // two unevaluated errors do not make each other deeper errors
        assertEquals(
            listOf("unevaluatedProperties@/", "unevaluatedProperties@/o"),
            names(ErrorFilter.filter(listOf(root, inner))),
        )
    }

    @Test
    fun `an unevaluated error stays beside a plain error at its own location and goes for one below`() {
        val unevaluated = err("/o", "properties/o/unevaluatedProperties", "unevaluatedProperties", property = "r")
        val same = err("/o", "properties/o/type", "type")
        val below = err("/o/x", "properties/o/properties/x/type", "type")

        assertEquals(
            listOf("unevaluatedProperties@/o", "type@/o"),
            names(ErrorFilter.filter(listOf(unevaluated, same))),
        )
        assertEquals(listOf("type@/o/x"), names(ErrorFilter.filter(listOf(unevaluated, below))))
    }

    @Test
    fun `unevaluated items go the same way`() {
        val unevaluated = err("", "unevaluatedItems", "unevaluatedItems")
        val below = err("/0", "prefixItems/0/type", "type")

        assertEquals(listOf("type@/0"), names(ErrorFilter.filter(listOf(unevaluated, below))))
    }

    @Test
    fun `an error of the same key at the same place is told once, another key is not the same`() {
        val first = err("/o", "a", "additionalProperties", property = "k")
        val repeat = err("/o", "b", "additionalProperties", property = "k")
        val other = err("/o", "c", "additionalProperties", property = "j")
        val keyword = err("/o", "d", "type")
        val place = err("/p", "e", "type")

        assertEquals(
            listOf("additionalProperties@/o", "additionalProperties@/o", "type@/o", "type@/p"),
            names(ErrorFilter.filter(listOf(first, repeat, other, keyword, place))),
        )
    }

    @Test
    fun `no errors stay no errors`() {
        assertEquals(emptyList<RawError>(), ErrorFilter.filter(emptyList()))
        assertNull(ErrorFilter.branchAt(listOf("type"), 0))
    }

    companion object {
        @JvmStatic
        fun steps(): Stream<Arguments> =
            Stream.of(
                Arguments.of("properties/a/type", 3, 1),
                Arguments.of("properties/a/properties/b/type", 4, 2),
                Arguments.of("patternProperties/^x/type", 2, 1),
                Arguments.of("items/type", 1, 1),
                Arguments.of("items/0/type", 2, 1),
                Arguments.of("items/0/type", 1, 1),
                Arguments.of("prefixItems/1/type", 2, 1),
                Arguments.of("contains/type", 1, 1),
                Arguments.of("additionalItems/type", 1, 1),
                Arguments.of("additionalProperties/type", 1, 1),
                Arguments.of("unevaluatedProperties/type", 1, 1),
                Arguments.of("unevaluatedItems/type", 1, 1),
                Arguments.of("allOf/0/properties/a/type", 4, 1),
                Arguments.of("anyOf/0/\$ref/properties/a/type", 5, 1),
                Arguments.of("oneOf/1/type", 2, 0),
                Arguments.of("dependencies/a/type", 2, 0),
                Arguments.of("dependentSchemas/a/type", 2, 0),
                Arguments.of("definitions/a/type", 2, 0),
                Arguments.of("\$defs/a/type", 2, 0),
                Arguments.of("if/then/not/\$ref/type", 4, 0),
                Arguments.of("properties/a/type", 0, 0),
                Arguments.of("properties/a/items/items/type", 4, 3),
                Arguments.of("properties/items/type", 2, 1),
                Arguments.of("patternProperties/properties/type", 2, 1),
                Arguments.of("dependencies/properties/type", 2, 0),
                Arguments.of("definitions/items/type", 2, 0),
                Arguments.of("items/properties/a/type", 3, 2),
            )

        @JvmStatic
        fun branches(): Stream<Arguments> =
            Stream.of(
                Arguments.of("oneOf/0/type", 0, 0),
                Arguments.of("anyOf/12/type", 0, 12),
                Arguments.of("properties/a/oneOf/1/type", 2, 1),
                Arguments.of("oneOf/0", 0, 0),
                Arguments.of("oneOf", 0, null),
                Arguments.of("properties/a/oneOf", 2, null),
                Arguments.of("oneOf/type", 0, null),
                Arguments.of("properties/oneOf/0/type", 1, null),
                Arguments.of("patternProperties/oneOf/0/type", 1, null),
                Arguments.of("definitions/anyOf/0/type", 1, null),
                Arguments.of("\$defs/anyOf/0/type", 1, null),
                Arguments.of("dependentSchemas/oneOf/0/type", 1, null),
                Arguments.of("dependencies/oneOf/0/type", 1, null),
                Arguments.of("allOf/0/type", 0, null),
                Arguments.of("type/oneOf/0", 1, 0),
            )
    }
}
