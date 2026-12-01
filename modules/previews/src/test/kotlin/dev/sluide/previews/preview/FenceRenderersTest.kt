package dev.sluide.previews.preview

import org.jsoup.nodes.Element
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

/** The fence registry ([FenceRenderers]) and one view's sessions ([FenceSessions]). */
class FenceRenderersTest {
    /** What the sessions of the fakes were told, in order. */
    private val calls = mutableListOf<String>()

    /**
     * Draws fences of [languages] except blank ones; its sessions log their calls to [calls] under [name], and with
     * [failsClosing] their close fails.
     */
    private inner class Fake(
        private val name: String,
        override val languages: Set<String>,
        private val failsClosing: Boolean = false,
    ) : FenceRenderer {
        val sessions = mutableListOf<Session>()

        override fun draws(block: FenceBlock) = block.code.isNotBlank()

        override fun session(
            rerender: () -> Unit,
            runLater: (Runnable) -> Unit,
        ) = Session(name, rerender, failsClosing).also { sessions += it }
    }

    private inner class Session(
        private val name: String,
        val rerender: () -> Unit,
        private val failsClosing: Boolean,
    ) : FenceSession {
        override fun placeholder(block: FenceBlock) = "<p>$name</p>"

        override fun insert(page: Element): List<String> {
            calls += "$name insert ${page.id()}"
            return listOf("$name inserted")
        }

        override fun assets() = listOf(asset(name))

        override fun drawAll(page: Element): List<String> {
            calls += "$name drawAll ${page.id()}"
            return listOf("$name drew")
        }

        override fun close() {
            calls += "$name close"
            check(!failsClosing) { "$name failed" }
        }
    }

    private val mermaid = Fake("mermaid", setOf("mermaid"))
    private val plantUml = Fake("plantuml", setOf("plantuml", "puml"))
    private val renderers = FenceRenderers(listOf(mermaid, plantUml))

    private fun asset(name: String) = PageAsset("/$name.css", PageAsset.Kind.STYLE)

    private fun block(
        language: String,
        code: String = "A -> B\n",
    ) = FenceBlock(language, code, 0, 2, "Line")

    @Test
    fun `a renderer is found by each of its languages, other languages have none`() {
        assertSame(mermaid, renderers.forLanguage("mermaid"))
        assertSame(plantUml, renderers.forLanguage("plantuml"))
        assertSame(plantUml, renderers.forLanguage("puml"))
        assertNull(renderers.forLanguage("kotlin"))
        assertNull(renderers.forLanguage(""))
    }

    @Test
    fun `a language two renderers draw fails, naming both`() {
        val other = object : FenceRenderer by plantUml {}

        val failure = assertFailsWith<IllegalStateException> { FenceRenderers(listOf(plantUml, mermaid, other)) }

        assertEquals(
            "fence language \"plantuml\" of both ${plantUml.javaClass.name} and ${other.javaClass.name}",
            failure.message,
        )
    }

    @Test
    fun `a view's sessions are one per renderer, made with the view's rerender`() {
        var rerenders = 0
        val sessions = renderers.sessions({ rerenders++ }, Runnable::run)

        assertEquals(listOf(1, 1), listOf(mermaid.sessions.size, plantUml.sessions.size))
        assertSame(mermaid.sessions.single(), sessions.sessionFor(block("mermaid")))
        assertSame(plantUml.sessions.single(), sessions.sessionFor(block("puml")))
        assertSame(plantUml.sessions.single(), sessions.sessionFor(block("plantuml")))
        plantUml.sessions.single().rerender()
        assertEquals(1, rerenders)
        renderers.sessions({}, Runnable::run)
        assertEquals(2, plantUml.sessions.size, "each view its own")
    }

    @Test
    fun `a block of no renderer, or one its renderer does not draw, has no session`() {
        val sessions = renderers.sessions({}, Runnable::run)

        assertNull(sessions.sessionFor(block("kotlin")))
        assertNull(sessions.sessionFor(block("plantuml", code = " \n")))
    }

    @Test
    fun `inserting, drawing and closing reach every session, their problems in order`() {
        val sessions = renderers.sessions({}, Runnable::run)
        val page = Element("body").id("page")

        assertEquals(listOf("mermaid inserted", "plantuml inserted"), sessions.insert(page))
        assertEquals(listOf("mermaid drew", "plantuml drew"), sessions.drawAll(page))
        sessions.close()

        assertEquals(
            listOf(
                "mermaid insert page",
                "plantuml insert page",
                "mermaid drawAll page",
                "plantuml drawAll page",
                "mermaid close",
                "plantuml close",
            ),
            calls,
        )
    }

    @Test
    fun `a page loads the assets of the sessions that wrote a placeholder for it, in the renderers' order`() {
        val sessions = renderers.sessions({}, Runnable::run)
        val page = Element("body")
        assertEquals(emptyList(), sessions.assets(), "before the first page")

        sessions.sessionFor(block("plantuml"))
        sessions.sessionFor(block("kotlin"))
        sessions.sessionFor(block("mermaid"))
        sessions.insert(page)
        assertEquals(listOf(asset("mermaid"), asset("plantuml")), sessions.assets())
        sessions.sessionFor(block("puml"))
        sessions.sessionFor(block("mermaid", code = " \n"))
        sessions.drawAll(page)
        assertEquals(listOf(asset("plantuml")), sessions.assets(), "the next page's only")
        sessions.sessionFor(block("plantuml", code = " \n"))
        sessions.insert(page)
        assertEquals(emptyList(), sessions.assets(), "a page without drawn fences")
    }

    @Test
    fun `closing closes every session when some fail, throwing the first failure with the others suppressed`() {
        val renderers =
            listOf(
                Fake("one", setOf("one"), failsClosing = true),
                Fake("two", setOf("two")),
                Fake("three", setOf("three"), true),
            )
        val sessions = FenceRenderers(renderers).sessions({}, Runnable::run)

        val failure = assertFailsWith<IllegalStateException> { sessions.close() }

        assertEquals("one failed", failure.message)
        assertEquals(listOf("three failed"), failure.suppressed.map { it.message })
        assertEquals(listOf("one close", "two close", "three close"), calls)
    }
}
