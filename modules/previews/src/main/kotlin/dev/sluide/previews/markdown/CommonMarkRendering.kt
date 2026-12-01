package dev.sluide.previews.markdown

import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.previews.preview.FenceRenderers
import dev.sluide.previews.preview.FenceSessions
import dev.sluide.previews.preview.MarkdownRendering
import dev.sluide.previews.preview.MarkdownSession
import dev.sluide.previews.preview.PageAsset
import org.jsoup.nodes.Element
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.nio.file.Path

/**
 * Markdown for other pages ([MarkdownRendering]) rendered by [MarkdownRenderer]: fenced code highlighted through
 * [highlighters], fences drawn by a session of each of the [fences]. Spring uses the constructor with the registries.
 */
@Component
class CommonMarkRendering internal constructor(
    private val highlighters: (String) -> SyntaxHighlighter?,
    private val fences: FenceRenderers,
) : MarkdownRendering {
    @Autowired
    constructor(highlighters: SyntaxHighlighters, fences: FenceRenderers) : this(highlighters::forLanguage, fences)

    override fun session(
        rerender: () -> Unit,
        runLater: (Runnable) -> Unit,
    ): MarkdownSession = CommonMarkSession(highlighters, fences.sessions(rerender, runLater))
}

/**
 * One view's Markdown: [MarkdownRenderer.body] with the view's [fences]; a page loads KaTeX ([MathAssets]) if it has
 * math (`.math`, as [MarkdownRenderer.page] decides it), and the assets of the fences it has.
 */
internal class CommonMarkSession(
    private val highlighters: (String) -> SyntaxHighlighter?,
    private val fences: FenceSessions,
) : MarkdownSession {
    /** Whether the page last inserted has math. */
    private var math = false

    override fun body(
        markdown: String,
        folder: Path,
        label: String,
    ): String = MarkdownRenderer.body(markdown, folder, highlighters, fences = fences, label = label).html()

    override fun insert(page: Element): List<String> {
        math = page.selectFirst(".math") != null
        return fences.insert(page)
    }

    override fun assets(): List<PageAsset> = (if (math) MathAssets.all else emptyList()) + fences.assets()

    override fun close() = fences.close()
}
