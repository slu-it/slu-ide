package dev.sluide.previews.preview

import org.jsoup.nodes.Element

/**
 * Draws ` ```fake ` fences, except those that say `skip`: each placeholder is a `div.fake` with an event handler (which
 * the sanitiser must drop) holding the fence's code, and [FakeSession.insert] turns the placeholders into `p.drawn`.
 */
internal class FakeFenceRenderer : FenceRenderer {
    val sessions = mutableListOf<FakeSession>()

    override val languages = setOf("fake")

    override fun draws(block: FenceBlock) = block.code != "skip\n"

    override fun session(
        rerender: () -> Unit,
        runLater: (Runnable) -> Unit,
    ) = FakeSession(rerender).also { sessions += it }

    /** The registry of this renderer only. */
    fun registry() = FenceRenderers(listOf(this))
}

internal class FakeSession(
    val rerender: () -> Unit,
) : FenceSession {
    /** The blocks it wrote placeholders for. */
    val blocks = mutableListOf<FenceBlock>()

    /** The pages inserted into, as they were before. */
    val inserted = mutableListOf<String>()

    var closed = false

    override fun placeholder(block: FenceBlock): String {
        blocks += block
        return "<div class=\"fake\" onclick=\"alert(1)\">${block.code}</div>"
    }

    override fun insert(page: Element): List<String> {
        inserted += page.html()
        page.select("div.fake").forEach { it.replaceWith(Element("p").addClass("drawn").text("drawn ${it.text()}")) }
        return listOf("fake problem")
    }

    override fun assets() = emptyList<PageAsset>()

    override fun drawAll(page: Element) = insert(page)

    override fun close() {
        closed = true
    }
}
