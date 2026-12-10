package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.markupediting.checkChange
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

internal class LinksTest {
    @ParameterizedTest(name = "{0} with {1} -> {2}")
    @MethodSource("links")
    fun `a link is the url with the text in brackets, or a link macro without a url`(
        input: String,
        url: String?,
        expected: String,
    ) = checkChange(input, expected) { text, selection -> insertLink(text, selection, url) }

    companion object {
        private fun link(
            input: String,
            url: String?,
            expected: String,
        ) = Arguments.of(input, url, expected)

        @JvmStatic
        fun links(): Stream<Arguments> =
            Stream.of(
                link("⟨text⟩", "https://x.org", "https://x.org[text]‸"),
                link("a ⟨text⟩ b", "https://x.org", "a https://x.org[text]‸ b"),
                link("‸", "https://x.org", "https://x.org[‸]"),
                link("⟨text⟩", null, "link:‸[text]"),
                link("a ⟨text⟩ b", null, "a link:‸[text] b"),
                link("‸", null, "link:‸[]"),
                link("⟨https://a.b/c⟩", null, "https://a.b/c[‸]"),
                link("x ⟨mailto:a@b.c⟩ y", "https://x.org", "x mailto:a@b.c[‸] y"),
                link("⟨a]b⟩", null, "link:‸[a\\]b]"),
                link("⟨a]b⟩", "https://x.org", "https://x.org[a\\]b]‸"),
            )
    }
}
