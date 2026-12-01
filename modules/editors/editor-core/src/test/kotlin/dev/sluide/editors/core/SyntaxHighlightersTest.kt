package dev.sluide.editors.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SyntaxHighlightersTest {
    private val kotlin = SyntaxHighlighter { emptyList() }
    private val groovy = SyntaxHighlighter { emptyList() }

    private class Scripts(
        private val languages: List<LanguageHighlighter>,
    ) : LanguageHighlighters {
        override fun languages() = languages
    }

    private class Builds(
        private val languages: List<LanguageHighlighter>,
    ) : LanguageHighlighters {
        override fun languages() = languages
    }

    private val registry =
        SyntaxHighlighters(
            listOf(
                Scripts(listOf(LanguageHighlighter(setOf("kotlin", "kt", "kts"), kotlin))),
                Builds(listOf(LanguageHighlighter(setOf("groovy", "gradle"), groovy))),
            ),
        )

    @Test
    fun `a language is found by its canonical id and its aliases`() {
        assertSame(kotlin, registry.forLanguage("kotlin"))
        assertSame(kotlin, registry.forLanguage("kts"))
        assertSame(groovy, registry.forLanguage("groovy"))
        assertSame(groovy, registry.forLanguage("gradle"))
        assertEquals(setOf("kotlin", "kt", "kts", "groovy", "gradle"), registry.ids)
    }

    @Test
    fun `a language is found in any case`() {
        assertSame(kotlin, registry.forLanguage("KT"))
        assertSame(groovy, registry.forLanguage("Gradle"))
    }

    @Test
    fun `an unknown language has no highlighter`() {
        assertNull(registry.forLanguage("cobol"))
        assertNull(registry.forLanguage(""))
    }

    @Test
    fun `every lookup gives the same instance and asks the contributors only once`() {
        var asked = 0
        val counted =
            SyntaxHighlighters(
                listOf(
                    LanguageHighlighters {
                        asked++
                        listOf(LanguageHighlighter(setOf("kotlin"), SyntaxHighlighter { emptyList() }))
                    },
                ),
            )

        assertSame(counted.forLanguage("kotlin"), counted.forLanguage("kotlin"))
        assertEquals(1, asked)
    }

    @Test
    fun `an id two modules contribute is refused, naming both`() {
        val error =
            assertFailsWith<IllegalStateException> {
                SyntaxHighlighters(
                    listOf(
                        Scripts(listOf(LanguageHighlighter(setOf("kotlin", "kt"), kotlin))),
                        Builds(listOf(LanguageHighlighter(setOf("groovy", "KT"), groovy))),
                    ),
                )
            }

        val message = error.message.orEmpty()
        assertTrue("\"kt\"" in message, message)
        assertTrue(Scripts::class.java.name in message, message)
        assertTrue(Builds::class.java.name in message, message)
    }

    @Test
    fun `an id one module contributes twice is refused`() {
        val error =
            assertFailsWith<IllegalStateException> {
                SyntaxHighlighters(
                    listOf(
                        Scripts(
                            listOf(
                                LanguageHighlighter(setOf("kotlin"), kotlin),
                                LanguageHighlighter(setOf("kotlin"), groovy),
                            ),
                        ),
                    ),
                )
            }

        val message = error.message.orEmpty()
        assertTrue("\"kotlin\"" in message, message)
        assertTrue(Scripts::class.java.name in message, message)
    }

    @Test
    fun `the language of a fence is its info string's first word, lower case`() {
        assertEquals("ts", registry.fenceLanguage(" TS title=\"x\""))
    }
}
