package dev.sluide.jsonyaml

import kotlin.test.Test
import kotlin.test.assertEquals

/** `unused-anchor` and `redefined-anchor`. */
class YamlAnchorWarningsTest {
    private fun check(text: String) = YamlChecks.check(text)

    private fun List<Finding>.where() = map { "${it.code}@${it.start}-${it.end}" }

    @Test
    fun `an anchor no alias uses is a warning on its name with the ampersand`() {
        val findings = check("a: &x 1\n")
        assertEquals(listOf("unused-anchor@3-5"), findings.where())
        assertEquals(FindingSeverity.WARNING, findings.single().severity)
        assertEquals("Anchor &x is never used.", findings.single().message)
        assertEquals(emptyList(), findings.single().fixes)
    }

    @Test
    fun `an alias uses the anchor, also as a key and in a merge`() {
        assertEquals(emptyList(), check("a: &x 1\nb: *x\n").where())
        assertEquals(emptyList(), check("&k a: 1\n*k : 2\n").where())
        assertEquals(emptyList(), check("b: &b {x: 1}\nd:\n  <<: *b\n").where())
        assertEquals(emptyList(), check("a: &a {x: 1}\nb: &b {y: 1}\nd:\n  <<: [*a, *b]\n").where())
    }

    @Test
    fun `an anchor on a collection and a tagged scalar is checked`() {
        assertEquals(listOf("unused-anchor@3-5"), check("a: &m {x: 1}\n").where())
        assertEquals(listOf("unused-anchor@3-5"), check("a: &s\n  b: 1\n").where())
        assertEquals(listOf("unused-anchor@9-11"), check("a: !!str &x y\n").where())
    }

    @Test
    fun `a definition again is a warning on the second and each later one`() {
        val text = "a: &x 1\nb: *x\nc: &x 2\nd: &x 3\ne: *x\n"
        val findings = check(text)
        assertEquals(
            listOf("redefined-anchor@${text.indexOf("&x 2")}-${text.indexOf("&x 2") + 2}"),
            findings.where().filter { it.startsWith("redefined") }.take(1),
        )
        assertEquals(
            listOf("redefined-anchor", "unused-anchor", "redefined-anchor"),
            findings.map { it.code },
        )
        assertEquals("&x is defined again; aliases below use this one.", findings.first().message)
        assertEquals(FindingSeverity.WARNING, findings.first().severity)
        assertEquals(text.indexOf("&x 3"), findings.last().start)
        assertEquals("Anchor &x is never used.", findings[1].message)
        assertEquals(text.indexOf("&x 2"), findings[1].start)
    }

    @Test
    fun `the same name in another document is not a redefinition`() {
        assertEquals(emptyList(), check("a: &x 1\nb: *x\n---\nc: &x 2\nd: *x\n").where())
    }

    @Test
    fun `no anchor warnings while the text has a syntax error`() {
        assertEquals(listOf("syntax"), check("a: &x 1\nb: [\n").map { it.code })
        assertEquals(listOf("syntax"), check("a: &x 1\nb: &x 2\nc: [\n").map { it.code })
    }

    @Test
    fun `no anchor warnings past the depth limit`() {
        val deep = "&x " + "[".repeat(YamlChecks.MAX_DEPTH + 1) + "]".repeat(YamlChecks.MAX_DEPTH + 1)
        assertEquals(listOf("syntax"), check(deep).map { it.code })
    }

    @Test
    fun `other findings and warnings are sorted by start`() {
        val findings = check("a: &x 1\nb: no\n")
        assertEquals(listOf("unused-anchor", "yaml11-boolean"), findings.map { it.code })
    }

    @Test
    fun `anchor warnings fill what the cap leaves and never push out other findings`() {
        val anchors = "- &x 1\n- &y 1\n"
        val room = check(anchors + "- no\n".repeat(999))
        assertEquals(1000, room.size)
        assertEquals("unused-anchor", room.first().code)
        assertEquals(listOf(2), room.filter { it.code == "unused-anchor" }.map { it.start })
        // the second &x is a redefinition: the first one's warning takes the room, the redefinition gets none
        val again = check("- &x 1\n- &x 1\n- *x\n" + "- no\n".repeat(999))
        assertEquals(1000, again.size)
        assertEquals(listOf("unused-anchor"), again.map { it.code }.filter { it.endsWith("anchor") })
        // room for two: the first &x unused, the second a redefinition; nothing after them
        val two = check("- &x 1\n- &x 1\n- &x 1\n- *x\n" + "- no\n".repeat(998))
        assertEquals(1000, two.size)
        assertEquals(
            listOf("unused-anchor", "redefined-anchor"),
            two.map { it.code }.filter { it.endsWith("anchor") },
        )
        val full = check(anchors + "- no\n".repeat(1500))
        assertEquals(1000, full.size)
        assertEquals(setOf("yaml11-boolean"), full.map { it.code }.toSet())
    }
}
