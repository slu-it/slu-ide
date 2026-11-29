package dev.sluide.jsonschema.match

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Duration

/** The edges of the glob rules: anchoring, brace and class syntax, `**` spellings, limits. */
class GlobBoundaryTest {
    @ParameterizedTest(name = "{0} on {1} is {2}")
    @CsvSource(
        // Only a leading slash anchors: it must be at the very start of the path.
        "/p/package.json, a//p/package.json, false",
        "/p/package.json, /p/package.json, true",
        // Classes: bounds are inclusive, a trailing dash is a dash, a leading ] is a member.
        "[b-d]x, ax, false",
        "[b-d]x, bx, true",
        "[b-d]x, dx, true",
        "[b-d]x, ex, false",
        "[a-]x, -x, true",
        "[a-]x, ax, true",
        "[a-]x, bx, false",
        "[]a].json, ].json, true",
        "[]a].json, a.json, true",
        "[]a].json, b.json, false",
        "[a].json, a.json, true",
        "[!a]x, !x, true",
        "[^a]x, ^x, true",
        "[!a]x, ax, false",
        "x(y).json, x(y).json, true",
        "x(y).json, xz.json, false",
        "[a]x, ]x, false",
        "[a-c]x, ]x, false",
        "[adc]x, bx, false",
        "[adc]x, dx, true",
        "[adc]x, ax, true",
        "[adc]x, cx, true",
        "x[ab]y, xay, true",
        "x[ab]y, xby, true",
        "x[ab]y, xcy, false",
        "x[!a]y, xby, true",
        "x[!a]y, xay, false",
        "[, [, true",
        "a[, a[, true",
        "a[, a, false",
        "a!b(c).json, a!b(c).json, true",
        "a!b(c).json, ab(c).json, false",
        "'{a}.{yml,yaml}', '{a}.yaml', true",
        "'{a}.{yml,yaml}', 'a.yaml', false",
        "'{a,{b,c},d}.json', d.json, true",
        "'{a,{b,c},d}.json', c.json, true",
        "'{a,{b,c},d}.json', e.json, false",
        "[a]b, a/b, false",
        "[!a-c]x, dx, true",
        "[!a-c]x, bx, false",
        "[^a-c]x, bx, false",
        "[a-c!]x, !x, true",
        "[a-c^]x, ^x, true",
        // Stars: `**` before a slash is any folders, otherwise any characters; three stars are two.
        "a**, a/b/c, true",
        "a**, a, true",
        "**, a/b/c, true",
        "***, a/b/c, true",
        "x/**/y, x/y, true",
        "x/**/y, x/a/b/y, true",
        "x/**/y, x/ay, false",
        "a**/b, a/b, true",
        "a**/b, ab, true",
        "a**/b, ax/y/b, true",
        "a**/b, a/bc, false",
        "***/b, x/y/b, true",
        "a***/b, ax/y/b, true",
        "a*, a/b, false",
        "a*, ab, true",
        "*, a, true",
        "a**b, a/x/b, true",
        "a**b, a/x/c, false",
        // Several stars with a memo: results must not mix up the positions.
        "*a*b*c.json, aXbYc.json, true",
        "*a*b*c.json, aXcYb.json, false",
        "*a*b*c.json, abc.json, true",
        "*a*b*c.json, cba.json, false",
        "**/a*/b*/c*.json, /r/ax/by/cz.json, true",
        "**/a*/b*/c*.json, /r/ax/cz/by.json, false",
        "a*a*a*a*b, aaaaaab, true",
        "a*a*a*a*b, aaab, false",
        // Not-groups.
        "a!b, a!b, true",
        "a!b, ab, false",
        "!, !, true",
        "x!(a|b)y, xcy, true",
        "x!(a|b)y, xay, false",
        "x!(a|b)y, xby, false",
        "x!(a|b)y, xy, true",
        "!(a|b)*.json, c-x.json, true",
        "!(a|b)*.json, a-x.json, true",
        "!(a).json, a.json, false",
        "!(a).json, b.json, true",
        "!(a).json, a/b.json, true",
        "!(*.test).json, a.json, true",
        "!(*.test).json, x.test.json, false",
        "!(a|(b|c)).json, 'b.json', true",
        "!(a|(b|c)).json, '(b|c).json', false",
        // Braces: nested groups, a group without a comma is literal, an unclosed one too.
        "'{a,{b,c}}.json', a.json, true",
        "'{a,{b,c}}.json', b.json, true",
        "'{a,{b,c}}.json', c.json, true",
        "'{a,{b,c}}.json', d.json, false",
        "'{a,{b,c}}.json', '{b.json', false",
        "'{a}.json', '{a}.json', true",
        "'{a}.json', a.json, false",
        "'x{a,b', 'x{a,b', true",
        "'x{a,b', xa, false",
        "'{a,b}{c,d}', ac, true",
        "'{a,b}{c,d}', bd, true",
        "'{a,b}{c,d}', ab, false",
        "'{,a}x', x, true",
        "'{,a}x', ax, true",
        "'{a(b,c)d,e}', 'a(b,c)d', true",
        "'{a(b,c)d,e}', e, true",
        "'{a(b,c)d,e}', 'a(b', false",
        "'a{b,c}d{e,f}', abde, true",
        "'a{b,c}d{e,f}', acdf, true",
        "'a{b,c}d{e,f}', abdg, false",
        "'a}b{c', 'a}b{c', true",
        "'}{', '}{', true",
    )
    fun `the edge of a rule`(
        pattern: String,
        path: String,
        expected: Boolean,
    ) {
        assertEquals(expected, Glob(pattern).matches(path), "$pattern on $path")
    }

    @Test
    fun `a path of the longest allowed length matches, one longer does not`() {
        val name = "/package.json"
        val longest = "a".repeat(Glob.MAX_PATH - name.length) + name
        assertEquals(Glob.MAX_PATH, longest.length)
        assertTrue(Glob("package.json").matches(longest))
        assertFalse(Glob("package.json").matches("a$longest"))
    }

    @Test
    fun `sixty-four spellings are fine, one more matches nothing`() {
        val sixtyFour = "{a,b}".repeat(6) + ".json"
        val over = "{a,b}".repeat(7) + ".json"
        assertTrue(Glob(sixtyFour).matches("ababab.json"))
        assertTrue(Glob(sixtyFour).matches("bbbbbb.json"))
        assertFalse(Glob(over).matches("abababa.json"))
        assertFalse(Glob(over).matches("bbbbbbb.json"))
        // Nested groups that multiply are counted the same way.
        assertFalse(Glob("{{a,b},{c,d}}".repeat(4) + "x").matches("acacx"))
    }

    @Test
    fun `a literal brace group before too many spellings, and too many groups at any depth, match nothing`() {
        val many = "{a,b}".repeat(7)
        assertFalse(Glob("{x}$many").matches("{x}" + "a".repeat(7)))
        assertFalse(Glob("{a,b}".repeat(8) + ".json").matches("a".repeat(8) + ".json"))
        assertFalse(Glob("{$many,x}.json").matches("x.json"))
        assertFalse(Glob("{$many,x}.json").matches("aaaaaaa.json"))
        // A group of exactly the allowed size next to a plain one still matches.
        assertTrue(Glob("{x}" + "{a,b}".repeat(6)).matches("{x}aaaaaa"))
    }

    @Test
    fun `a group that is too big in an alternative or behind it makes the whole pattern match nothing`() {
        // The big group is behind the first alternatives: the pattern has no spellings, not those of the rest.
        assertFalse(Glob("{x,y" + "{a,b}".repeat(8) + "}").matches("x"))
        assertFalse(Glob("{x,{y," + "{a,b}".repeat(7) + "}}").matches("x"))
        assertFalse(Glob("{x,y}" + "{a,b}".repeat(7)).matches("xaaaaaaa"))
    }

    @Test
    fun `a bang that is not followed by a paren is a plain character even with a paren group later`() {
        assertTrue(Glob("a!b(c)").matches("/p/a!b(c)"))
        assertFalse(Glob("a!b(c)").matches("/p/ab(c)"))
        assertFalse(Glob("a!b(c)").matches("/p/axyz"))
    }

    @Test
    fun `a negated class takes the one character out`() {
        assertTrue(Glob("[^a].json").matches("b.json"))
        assertFalse(Glob("[^a].json").matches("a.json"))
        assertTrue(Glob("[!a].json").matches("b.json"))
        assertFalse(Glob("[!a].json").matches("a.json"))
    }

    @Test
    fun `a pattern that would take exponential time without the memo is fast`() {
        // Thirty-one a's are needed and the path has thirty: every way of placing them fails.
        val pattern = "*a".repeat(31) + "*"
        assertTimeoutPreemptively(Duration.ofSeconds(5)) {
            assertFalse(Glob(pattern).matches("a".repeat(30)))
        }
    }

    @Test
    fun `a set matches by its positive patterns minus its negated ones`() {
        val set = GlobSet(listOf("!(a).json", "!b.json"))
        // `!(` starts an extglob that matches, `!b.json` takes b.json out.
        assertTrue(set.matches("c.json"))
        assertFalse(set.matches("b.json"))
        assertTrue(GlobSet(listOf("!(a).json")).matches("c.json"))
        assertFalse(GlobSet(listOf("!(a).json")).matches("a.json"))
        assertFalse(GlobSet(listOf("*.json", "!c.json", "!(x).json")).matches("c.json"))
        assertTrue(GlobSet(listOf("*.json", "!c.json")).matches("d.json"))
        assertFalse(GlobSet(emptyList()).matches("d.json"))
        // A list of only negations has no pattern that could match, not even a file named like one.
        assertFalse(GlobSet(listOf("!package.json")).matches("/p/!package.json"))
    }
}
