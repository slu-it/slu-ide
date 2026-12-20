package dev.sluide.testruns.ui

import org.junit.jupiter.api.assertTimeoutPreemptively
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

internal class OutputLinkTest {
    /** The links of [line] as the text they cover, the path and the line. */
    private fun links(line: String) =
        outputLinks(line).map { Triple(line.substring(it.start, it.end), it.path, it.line) }

    @Test
    fun `a compiler location with line and column is a link over all of it`() {
        assertEquals(
            listOf(Triple("demo/src/lib.rs:38:9", "demo/src/lib.rs", 38)),
            links("   --> demo/src/lib.rs:38:9"),
        )
    }

    @Test
    fun `a panic location ends before the colon that follows it`() {
        assertEquals(
            listOf(Triple("src/main.rs:3:5", "src/main.rs", 3)),
            links("thread 'tests::fails' panicked at src/main.rs:3:5:"),
        )
    }

    @Test
    fun `a path with a line alone, dots, dashes and underscores, and several on a line are links`() {
        assertEquals(
            listOf(
                Triple("src/main.rs:3", "src/main.rs", 3),
                Triple("my-crate/tests/api_v1.2.rs:10:2", "my-crate/tests/api_v1.2.rs", 10),
                Triple("Cargo.toml:7", "Cargo.toml", 7),
                Triple("/home/u/demo/x.rs:5", "/home/u/demo/x.rs", 5),
            ),
            links("src/main.rs:3 then my-crate/tests/api_v1.2.rs:10:2, (Cargo.toml:7) /home/u/demo/x.rs:5"),
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "started at 12:30 today",
            "see https://example.com:8080/a.rs",
            "see http://example.rs:80",
            "version v1.2:3",
            "a file name.rs: with no line",
            "a word.rs:12abc",
            "a path/x.rs:5/more",
            "src/lib.rs:99999999999",
        ],
    )
    fun `times, URLs, numbers and broken places are no links`(line: String) {
        assertEquals(emptyList(), links(line))
    }

    @Test
    fun `a Windows path is not taken whole`() {
        assertEquals(listOf("win.rs"), links("path\\win.rs:3").map { it.second })
    }

    @Test
    fun `a long line of path characters is read in linear time`() {
        val hostile = "a." + "a".repeat(65_000) + " " + "a.b/".repeat(16_000)
        assertTimeoutPreemptively(Duration.ofSeconds(5)) { assertEquals(emptyList(), outputLinks(hostile)) }
    }

    @Test
    fun `the spans of lines joined count their line breaks and keep only accepted paths`() {
        assertEquals(
            listOf(9 to 21, 22 to 28),
            linkSpans(listOf("ok", "  --> src/a.rs:1:2", "x.rs:3 y.rs:4"), isLink = { it != "y.rs" }),
        )
    }

    @Test
    fun `lines without links have no spans`() {
        assertEquals(emptyList(), linkSpans(listOf("ok", "x.rs:3"), isLink = { false }))
    }
}
