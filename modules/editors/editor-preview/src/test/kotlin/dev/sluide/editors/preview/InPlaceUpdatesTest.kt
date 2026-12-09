package dev.sluide.editors.preview

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which pages a view updates in place and which it loads whole (ADR 0209). */
class InPlaceUpdatesTest {
    private var mechanism: LiveUpdate? = LiveUpdate.MORPH
    private var pageLoaded = true

    /** What the view did, in order: "load <text>", "morph <text>", "swap <text>", each with " measured" if it had one. */
    private val done = mutableListOf<String>()

    /** What the page was given in place: "morph <body>" or "swap <body>"; the body is the text. */
    private val inPage = mutableListOf<String>()

    /** Whether the page takes an in-place update. */
    private var pageTakes = true

    private val updates =
        InPlaceUpdates(
            { mechanism },
            { pageLoaded },
            { done += "load ${it.text}${measured(it)}" },
            { how, body ->
                inPage += "${how.name.lowercase()} $body"
                pageTakes
            },
        ) { done += "${inPage.last()}${measured(it)}" }

    private fun measured(arrived: ArrivedPage) = if (arrived.measure != null) " measured" else ""

    private fun arrive(
        text: String,
        frame: String = "f",
    ) = updates.apply(ArrivedPage(BuiltPage("<html>$text", frame, text), text, LiveMeasure(1, text.length)))

    @ParameterizedTest
    @EnumSource(LiveUpdate::class, names = ["MORPH", "SWAP"])
    fun `a page with the shown page's frame is updated in place, measured`(update: LiveUpdate) {
        mechanism = update
        arrive("a")
        updates.loadEnded()
        arrive("b")

        assertEquals(listOf("load a measured", "${update.name.lowercase()} b measured"), done)
    }

    @ParameterizedTest
    @EnumSource(LiveUpdate::class, names = ["RELOAD", "LOAD"])
    fun `a preview of another mechanism loads every page whole`(update: LiveUpdate) {
        mechanism = update
        arrive("a")
        updates.loadEnded()
        arrive("b")

        assertEquals(listOf("load a measured", "load b measured"), done)
    }

    @Test
    fun `a save-only preview loads every page whole`() {
        mechanism = null
        arrive("a")
        updates.loadEnded()
        arrive("b")

        assertEquals(listOf("load a measured", "load b measured"), done)
    }

    @Test
    fun `a page with another frame loads whole, and the next one with its frame is updated in place`() {
        arrive("a")
        updates.loadEnded()
        arrive("b", frame = "g")
        updates.loadEnded()
        arrive("c", frame = "g")

        assertEquals(listOf("load a measured", "load b measured", "morph c measured"), done)
    }

    @Test
    fun `while the shown page is not loaded a page loads whole`() {
        arrive("a")
        updates.loadEnded()
        pageLoaded = false
        arrive("b")

        assertEquals(listOf("load a measured", "load b measured"), done)
    }

    @Test
    fun `the first page loads whole, also with the frame a page would have`() {
        arrive("a", frame = "")

        assertEquals(listOf("load a measured"), done)
    }

    @Test
    fun `a page that arrives while a load runs shows after it, the newest one, unmeasured`() {
        arrive("a")
        arrive("b")
        arrive("c")
        assertEquals(listOf("load a measured"), done, "nothing while the load runs")

        updates.loadEnded()
        assertEquals(listOf("load a measured", "morph c"), done)

        updates.loadEnded()
        assertEquals(listOf("load a measured", "morph c"), done, "once")
    }

    @Test
    fun `a page that waited for a load and has another frame loads whole after it`() {
        arrive("a")
        arrive("b", frame = "g")
        updates.loadEnded()
        arrive("c", frame = "g")

        assertEquals(listOf("load a measured", "load b"), done, "c waits for b's load")
        updates.loadEnded()
        assertEquals(listOf("load a measured", "load b", "morph c"), done)
    }

    @Test
    fun `a preview of another mechanism loads a page that arrives while a load runs at once`() {
        mechanism = LiveUpdate.RELOAD
        arrive("a")
        arrive("b")

        assertEquals(listOf("load a measured", "load b measured"), done)
    }

    @Test
    fun `a forgotten view drops the page that waits and loads the next one whole`() {
        arrive("a")
        arrive("b")
        updates.forget()
        updates.loadEnded()
        assertEquals(listOf("load a measured"), done, "b dropped")

        arrive("c")
        assertEquals(listOf("load a measured", "load c measured"), done)
    }

    @Test
    fun `a page the shown page cannot take in place loads whole`() {
        arrive("a")
        updates.loadEnded()
        pageTakes = false
        arrive("b")

        assertEquals(listOf("morph b"), inPage)
        assertEquals(listOf("load a measured", "load b measured"), done)
    }
}
