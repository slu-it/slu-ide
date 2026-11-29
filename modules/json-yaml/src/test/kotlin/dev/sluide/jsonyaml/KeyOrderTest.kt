package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/** The key order of Sort Keys: natural, case-insensitive, ties by code point. */
class KeyOrderTest {
    private fun sign(n: Int) = n.coerceIn(-1, 1)

    @ParameterizedTest(name = "[{index}] {0} < {1}")
    @CsvSource(
        "a2,a10",
        "a9,a10",
        "a01,a1",
        "a1,a01x",
        "a,b",
        "A,b",
        "a,B",
        "Name,name",
        "NAME,Name",
        "NAME,name",
        "1,a",
        "a1,aa",
        "'',a",
        "a,ab",
        "a007,a08",
        "x1y2,x1y10",
        "file9.txt,file10.txt",
        "a99999999999999999999,a100000000000000000000",
        "a90,a100",
        "a109,a110",
        "a0,a00",
        "a15,a16",
        "a1234,a1235",
        "a/,a0",
        "a9,a:",
        "a0,a1",
        "a8,a9",
        "a9b,a10",
        "0,00",
        "a1:,a1a",
        "a1/,a1a",
    )
    fun `the first key sorts before the second`(
        first: String,
        second: String,
    ) {
        assertEquals(-1, sign(KeyOrder.compare(first, second)), "$first vs $second")
        assertEquals(1, sign(KeyOrder.compare(second, first)), "$second vs $first")
    }

    @ParameterizedTest(name = "[{index}] {0} > {1}")
    @CsvSource(
        "a02,a1",
        "a0010,a9",
        "a:,a9",
        "a0,a/",
        "a10,a9",
        "a25,a15",
        "a099,a98",
        "a1b,a1a",
    )
    fun `the first key sorts after the second`(
        first: String,
        second: String,
    ) {
        assertEquals(1, sign(KeyOrder.compare(first, second)), "$first vs $second")
        assertEquals(-1, sign(KeyOrder.compare(second, first)), "$second vs $first")
    }

    @Test
    fun `equal strings compare equal`() {
        assertEquals(0, KeyOrder.compare("", ""))
        assertEquals(0, KeyOrder.compare("a01", "a01"))
    }

    @Test
    fun `a digit sorts by its code point beside other characters`() {
        assertTrue(KeyOrder.compare("a1", "a_") < 0)
        assertTrue(KeyOrder.compare("a/", "a1") < 0)
    }

    @Test
    fun `a supplementary character sorts after U+FFFD by code point`() {
        val emoji = String(Character.toChars(0x1F600))
        assertTrue(KeyOrder.compare("�", emoji) < 0)
        assertTrue(KeyOrder.compare(emoji, "�") > 0)
        assertTrue(KeyOrder.compare("", emoji) < 0)
        assertTrue(KeyOrder.compare("a", "a$emoji") < 0)
    }

    @Test
    fun `characters that fold to each other tie, then the code point decides`() {
        assertTrue(KeyOrder.compare("B", "b") < 0)
        assertTrue(KeyOrder.compare("É", "é") < 0)
    }

    @Test
    fun `sorting a list is stable for equal keys`() {
        val items = listOf("b" to 1, "a" to 2, "b" to 3, "a" to 4, "a" to 5)
        val sorted = items.sortedWith { x, y -> KeyOrder.compare(x.first, y.first) }
        assertEquals(listOf(2, 4, 5, 1, 3), sorted.map { it.second })
    }

    @Test
    fun `the order is a total order on a sample`() {
        val sample = listOf("", "a", "A", "a1", "a01", "a2", "a10", "b", "B", "1", "10", "_", "é", "É", "�", "😀")
        for (x in sample) {
            for (y in sample) {
                assertEquals(-sign(KeyOrder.compare(y, x)), sign(KeyOrder.compare(x, y)), "$x $y")
                for (z in sample) {
                    if (KeyOrder.compare(x, y) <= 0 && KeyOrder.compare(y, z) <= 0) {
                        assertTrue(KeyOrder.compare(x, z) <= 0, "$x $y $z")
                    }
                }
            }
        }
    }
}
