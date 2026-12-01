package dev.sluide.editors.notebook

import dev.sluide.editors.preview.MarkdownRendering
import dev.sluide.editors.preview.MarkdownSession
import dev.sluide.editors.preview.PageAsset
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.safety.Safelist
import java.nio.file.Path

/**
 * Markdown for the notebook's tests without a Markdown engine: only `![alt](src)` becomes an image, everything else
 * stays text, and what a real renderer's sanitiser would drop (scripts, unknown tags) is dropped. Each session records
 * what the notebook asked of it.
 */
class FakeMarkdown(
    private val assets: List<PageAsset> = emptyList(),
) : MarkdownRendering {
    val sessions = mutableListOf<FakeMarkdownSession>()
    var rerender: () -> Unit = {}

    override fun session(
        rerender: () -> Unit,
        runLater: (Runnable) -> Unit,
    ): MarkdownSession {
        this.rerender = rerender
        return FakeMarkdownSession(assets).also { sessions += it }
    }
}

class FakeMarkdownSession(
    private val assets: List<PageAsset>,
) : MarkdownSession {
    /** The `markdown to label` of each call of [body]. */
    val bodies = mutableListOf<Pair<String, String>>()

    /** The pages [insert] saw, as HTML. */
    val inserted = mutableListOf<String>()

    var closed = false

    override fun body(
        markdown: String,
        folder: Path,
        label: String,
    ): String {
        bodies += markdown to label
        val html = markdown.replace(IMAGE) { "<img alt=\"${it.groupValues[1]}\" src=\"${it.groupValues[2]}\">" }
        return Jsoup.clean(html, "", Safelist.relaxed().preserveRelativeLinks(true))
    }

    override fun insert(page: Element): List<String> {
        inserted += page.html()
        return emptyList()
    }

    override fun assets() = assets

    override fun close() {
        closed = true
    }

    private companion object {
        val IMAGE = Regex("""!\[([^\]]*)]\(([^)]*)\)""")
    }
}
