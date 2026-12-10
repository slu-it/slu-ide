package dev.sluide.editors.preview

import org.jsoup.Jsoup
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals

class EmbedRemoteImagesTest {
    private val fetched = mutableListOf<URI>()

    private val known = mapOf("https://example.test/b.png" to FetchedImage("image/png", byteArrayOf(4, 5)))

    private val images =
        ImageFetcher {
            fetched += it
            known[it.toString()]
        }

    private fun body(vararg srcs: String) =
        Jsoup.parseBodyFragment(srcs.joinToString("") { "<img src=\"$it\">" }).body()

    @Test
    fun `a remote image is replaced by a data URI, each address is fetched once, a failed one too`() {
        val body =
            body(
                "https://example.test/b.png",
                "https://example.test/b.png",
                "https://example.test/gone.png",
                "https://example.test/gone.png",
            )

        val left = embedRemoteImages(body, images)

        assertEquals(
            listOf(
                "data:image/png;base64,BAU=",
                "data:image/png;base64,BAU=",
                "https://example.test/gone.png",
                "https://example.test/gone.png",
            ),
            body.select("img").map { it.attr("src") },
        )
        assertEquals(
            listOf("https://example.test/b.png", "https://example.test/gone.png"),
            fetched.map { it.toString() },
        )
        assertEquals(listOf("https://example.test/gone.png"), left)
    }

    @Test
    fun `only http and https addresses are fetched, in any case and with spaces around`() {
        val body =
            body(
                "ftp://example.test/a.png",
                "file://server/share/x.png",
                "local.png",
                "a b.png",
                "data:image/png;base64,AQ==",
            )
        embedRemoteImages(body, images)
        assertEquals(emptyList(), fetched)

        val upper = body(" HTTPS://example.test/b.png ")
        // The fake knows the address in lower case only, so the fetch fails; what counts is that it was made.
        embedRemoteImages(upper, images)
        assertEquals(listOf("https://example.test/b.png"), fetched.map { it.toString().lowercase() })
    }

    @Test
    fun `the images left are listed once each, in page order, without data URIs`() {
        val body =
            body("local.png", "data:image/png;base64,AQ==", "https://example.test/gone.png", "local.png", "other.png")

        assertEquals(
            listOf("local.png", "https://example.test/gone.png", "other.png"),
            embedRemoteImages(body, images),
        )
    }
}
