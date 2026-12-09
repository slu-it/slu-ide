package dev.sluide.editors.asciidoc.engine

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import kotlin.test.assertEquals

class DocumentTitleLineTest {
    @ParameterizedTest
    @MethodSource("headers")
    fun `finds the title line after what the header parser skips`(
        text: String,
        expected: Int?,
    ) {
        assertEquals(expected, documentTitleLine(text))
    }

    companion object {
        @JvmStatic
        fun headers() =
            listOf(
                arrayOf<Any?>("= Title\n", 0),
                arrayOf<Any?>("\n\n= Title\n", 2),
                arrayOf<Any?>("// comment\n:attr: value\n:!other:\n= Title\n", 3),
                arrayOf<Any?>("////\n= Not this\n////\n= Title\n", 3),
                arrayOf<Any?>("[[top]]\n[.role]\n.Block title\n# Markdown Title\n", 3),
                arrayOf<Any?>("////\nunclosed comment\n= Title\n", null),
                arrayOf<Any?>("///\n= Title\n", null),
                arrayOf<Any?>("Text first\n= Title\n", null),
                arrayOf<Any?>("== Section\n", null),
                arrayOf<Any?>("=Title\n", null),
                arrayOf<Any?>("", null),
            )
    }
}
