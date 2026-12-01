package dev.sluide.previews.markdown

import dev.sluide.fileviewers.SyntaxHighlighter
import dev.sluide.fileviewers.fenceLanguage
import dev.sluide.previews.TextMarks
import dev.sluide.previews.image.imageTypes
import dev.sluide.previews.preview.FenceBlock
import dev.sluide.previews.preview.FenceSessions
import dev.sluide.previews.preview.HtmlPage
import dev.sluide.previews.preview.LinkTarget
import dev.sluide.previews.preview.Vendor
import dev.sluide.previews.preview.resolveLink
import dev.sluide.previews.preview.writeHighlighted
import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.heading.anchor.HeadingAnchorExtension
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.node.Block
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Node
import org.commonmark.node.SourceSpan
import org.commonmark.parser.IncludeSourceSpans
import org.commonmark.parser.Parser
import org.commonmark.renderer.NodeRenderer
import org.commonmark.renderer.html.AttributeProvider
import org.commonmark.renderer.html.HtmlNodeRendererContext
import org.commonmark.renderer.html.HtmlRenderer
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist
import java.io.IOException
import java.nio.file.Path
import java.util.Base64
import java.util.UUID
import kotlin.io.path.extension
import kotlin.io.path.fileSize
import kotlin.io.path.isRegularFile
import kotlin.io.path.readBytes
import dev.sluide.fileviewers.frontMatter as frontMatterOf

/**
 * Renders Markdown (CommonMark with GitHub's tables, strikethrough, task lists and autolinks) to the HTML page of the
 * preview (ADR 0016):
 * - every block element carries `data-line`, its first line in the source (0-based), for scroll sync;
 * - fenced code with a known language is highlighted like the code views (`<span class="keyword">`…);
 * - front matter of a Markdown file (not of a notebook cell) is a highlighted `pre.front-matter` block (ADR 0157);
 * - math ([MarkdownMath]) is typeset by KaTeX, bundled in `vendor/katex` and only added to pages that have math;
 * - ` ```mermaid ` fences are drawn by Mermaid (`vendor/mermaid`, only on pages with diagrams), from the source kept in
 *   `data-source`, so that they can be drawn again in the other colour scheme;
 * - for the preview of a file, texts and inline code are `<span data-o>` runs carrying their source offsets
 *   ([SourceOffsetRenderer]), so that the page's text marks (`TextMarks`) can highlight source ranges (ADR 0166);
 * - the HTML is sanitised: Markdown files may contain HTML, and scripts or event handlers must not run;
 * - local images (relative or `file:`) are embedded as `data:` URIs, since a page loaded from a string may not read
 *   files; links keep their `href` as written and are resolved by `PreviewFileView` when clicked;
 * - the page brings its stylesheet and the script that `PreviewFileView` calls.
 */
internal object MarkdownRenderer {
    private val extensions =
        listOf(
            TablesExtension.create(),
            StrikethroughExtension.create(),
            TaskListItemsExtension.create(),
            AutolinkExtension.create(),
            HeadingAnchorExtension.create(),
            MarkdownMath,
        )

    private val parser = parser(IncludeSourceSpans.BLOCKS)

    /** With the source spans of inlines too, for [SourceOffsetRenderer]; they cost a little, so only there. */
    private val inlineParser = parser(IncludeSourceSpans.BLOCKS_AND_INLINES)

    private fun parser(spans: IncludeSourceSpans) =
        Parser
            .builder()
            .extensions(extensions)
            .includeSourceSpans(spans)
            .build()

    private fun rendererBuilder(
        fences: FenceSessions?,
        label: String,
        highlighters: (String) -> SyntaxHighlighter?,
    ) = HtmlRenderer
        .builder()
        .extensions(extensions)
        .attributeProviderFactory { AttributeProvider { node, _, attributes -> sourceLine(node, attributes) } }
        .nodeRendererFactory { FencedCodeRenderer(it, fences, label, highlighters) }

    private val safelist =
        Safelist
            .relaxed()
            .addTags("del", "s", "hr", "input", "details", "summary", "kbd", "mark")
            .addAttributes(":all", "data-line", "class", "id", "align")
            .addAttributes("pre", "data-source")
            .addAttributes("span", "data-o")
            .addAttributes("input", "type", "checked", "disabled")
            .addAttributes("details", "open")
            .addProtocols("a", "href", "file")
            .addProtocols("img", "src", "file")
            .preserveRelativeLinks(true)

    private val outputSettings = Document.OutputSettings().prettyPrint(false)

    private val stylesheet = HtmlPage.resource("preview.css")
    private val script = HtmlPage.resource("preview.js")

    /**
     * The preview page of [markdown], a file in [folder], with source offsets on its texts and text marks; its fences
     * drawn by the view's [fences] if given.
     */
    fun render(
        markdown: String,
        folder: Path,
        highlighters: (String) -> SyntaxHighlighter?,
        dark: Boolean = false,
        fences: FenceSessions? = null,
    ): String {
        val body = body(markdown, folder, highlighters, frontMatter = true, sourceOffsets = true, fences)
        fences?.insert(body)
        return page(body, dark, textMarks = true)
    }

    /**
     * The syntax tree of [markdown], with source spans on its blocks, and on its inlines with [inlines]; see
     * [MarkdownOutline]. With [frontMatter] (a Markdown file, not a notebook cell), front matter at the start becomes
     * a [FrontMatterBlock].
     */
    internal fun parse(
        markdown: String,
        frontMatter: Boolean = false,
        inlines: Boolean = false,
    ): Node {
        val parser = if (inlines) inlineParser else parser
        val found = (if (frontMatter) frontMatterOf(markdown) else null) ?: return parser.parse(markdown)
        // Its lines become blank lines of the same length, so that everything after it keeps its line and offset.
        val blank = markdown.substring(0, found.end).replace(NOT_LINE_BREAK, " ")
        val document = parser.parse(blank + markdown.substring(found.end))
        val block =
            FrontMatterBlock(found.language, markdown.substring(found.contentStart, found.contentEnd))
        block.addSourceSpan(SourceSpan.of(0, 0, 0, 0))
        document.prependChild(block)
        return document
    }

    /**
     * The rendered, sanitised content of [markdown], a file in [folder], with local images embedded; with
     * [sourceOffsets], its texts are `<span data-o>` runs ([SourceOffsetRenderer]). With [fences], a fence that one of
     * them draws is its session's placeholder, which [FenceSessions.insert] or [FenceSessions.drawAll] replaces after
     * the sanitiser (whose safelist drops `data:` images); its errors' lines are called [label]. Other fences are
     * highlighted code, plain code if [highlighters] has no highlighter for their language.
     */
    fun body(
        markdown: String,
        folder: Path,
        highlighters: (String) -> SyntaxHighlighter?,
        frontMatter: Boolean = false,
        sourceOffsets: Boolean = false,
        fences: FenceSessions? = null,
        label: String = "Line",
    ): Element {
        if (!sourceOffsets) {
            val rendering = rendererBuilder(fences, label, highlighters).build()
            return sanitized(rendering.render(parse(markdown, frontMatter)), folder)
        }
        // A name the file's HTML cannot know, so that only the runs end up with `data-o`.
        val attribute = "data-o-" + UUID.randomUUID().toString().replace("-", "")
        val rendering =
            rendererBuilder(fences, label, highlighters).nodeRendererFactory {
                SourceOffsetRenderer(it, markdown, attribute)
            }
        return sanitized(rendering.build().render(parse(markdown, frontMatter, inlines = true)), folder, attribute)
    }

    /**
     * [html] from a file in [folder], sanitised like rendered Markdown, with local images embedded. Its `data-o`
     * attributes are dropped: only the attribute [offsets] (a name of one rendering, [SourceOffsetRenderer]) becomes
     * `data-o`.
     */
    fun sanitized(
        html: String,
        folder: Path,
        offsets: String? = null,
    ): Element {
        // The base URI only lets jsoup keep relative links; the page itself has no base, so `#part` stays on the page.
        val dirty = Jsoup.parseBodyFragment(html, folder.toUri().toString())
        dirty.select("[data-o]").removeAttr("data-o")
        if (offsets != null) {
            for (run in dirty.select("[$offsets]")) {
                run.attr("data-o", run.attr(offsets))
                run.removeAttr(offsets)
            }
        }
        val clean =
            Cleaner(safelist)
                .clean(dirty)
                .apply { outputSettings(outputSettings) }
                .body()
                .html()
        val body = Jsoup.parseBodyFragment(clean).apply { outputSettings(outputSettings) }.body()
        // `input` is allowed for task-list checkboxes; any other input would be a working control.
        body.select("input:not([type=checkbox])").remove()
        body.select("img[src]").forEach { image ->
            embeddedImage(image.attr("src"), folder)?.let { image.attr("src", it) }
        }
        return body
    }

    /**
     * The preview page around [body] (sanitised content): our stylesheet and script, and KaTeX or Mermaid if it has
     * math or diagrams. A [standalone] page is for a browser, with its math typeset and its diagrams drawn already
     * ([MarkdownHtmlExport]): its only script follows the reader's colour scheme and adds a button to switch it
     * ([dark] is ignored), and it has KaTeX's stylesheet only if it has typeset math (`.math-rendered`). It has a
     * [title] and [extraStyles] after all other styles. A page that is not [standalone] gets the script of `TextMarks`
     * with [textMarks].
     */
    fun page(
        body: Element,
        dark: Boolean,
        standalone: Boolean = false,
        title: String? = null,
        extraStyles: List<String> = emptyList(),
        textMarks: Boolean = false,
    ): String {
        val classes = (if (standalone) listOf("standalone") else emptyList()) + body.classNames()
        if (standalone) {
            val katex = if (body.selectFirst(".math-rendered") != null) listOf(Vendor.katexCss) else emptyList()
            val styles = listOf(stylesheet) + katex + EXPORT_STYLESHEET + extraStyles
            return HtmlPage.render(false, styles, listOf(THEME_SCRIPT), classes, title) { append(body.html()) }
        }
        val math = body.selectFirst(".math") != null
        val diagrams = body.selectFirst("pre.mermaid") != null
        // Each library in a script of its own, then the call that starts it.
        val scripts =
            listOf(script) +
                (if (math) listOf(Vendor.katexJs, "sluide.renderMath();") else emptyList()) +
                (if (diagrams) listOf(Vendor.mermaidJs, "sluide.renderDiagrams();") else emptyList()) +
                // After our script, which sets `window.sluide` anew.
                (if (textMarks) listOf(TextMarks.SCRIPT) else emptyList())
        val styles = (if (math) listOf(stylesheet, Vendor.katexCss) else listOf(stylesheet)) + extraStyles
        return HtmlPage.render(dark, styles, scripts, classes, title) { append(body.html()) }
    }

    /** A local image at [src] (relative to [folder] or `file:`) as a `data:` URI, or `null` to keep [src]. */
    private fun embeddedImage(
        src: String,
        folder: Path,
    ): String? {
        val file = (resolveLink(src, folder) as? LinkTarget.File)?.path ?: return null
        val type = imageTypes[file.extension.lowercase()] ?: return null
        return try {
            if (!file.isRegularFile() || file.fileSize() > MAX_IMAGE_BYTES) return null
            "data:$type;base64," + Base64.getEncoder().encodeToString(file.readBytes())
        } catch (_: IOException) {
            null
        }
    }

    private val NOT_LINE_BREAK = Regex("[^\n]")

    /** The largest image that is embedded in a page. */
    internal const val MAX_IMAGE_BYTES = 10L * 1024 * 1024

    // Follows the reader's colour scheme and adds a button to switch it for as long as the page is open (nothing is
    // stored); a later change of the system scheme applies again. Created here so that a page without JavaScript has
    // no dead control.
    private const val THEME_SCRIPT =
        """
(function () {
    var dark = function () { return document.body.classList.contains('dark'); };
    // A copy of the page saved by a browser already has the button.
    var button = document.querySelector('.theme-toggle');
    var existing = !!button;
    if (!existing) {
        button = document.createElement('button');
        button.type = 'button';
        button.className = 'theme-toggle';
    }
    var sync = function () {
        var label = dark() ? 'Switch to light theme' : 'Switch to dark theme';
        button.setAttribute('aria-label', label);
        button.title = label;
        button.textContent = dark() ? '\u2600' : '\u263E';
    };
    button.addEventListener('click', function () {
        document.body.classList.toggle('dark');
        sync();
    });
    if (!existing) document.body.appendChild(button);
    sync();
    var query = window.matchMedia && matchMedia('(prefers-color-scheme: dark)');
    if (query) {
        var follow = function () {
            document.body.classList.toggle('dark', query.matches);
            sync();
        };
        follow();
        if (query.addEventListener) query.addEventListener('change', follow);
        else if (query.addListener) query.addListener(follow);
    }
})();
"""

    // A drawn diagram in the variant of the colour scheme, laid out like pre.mermaid in preview.css; display math like
    // .math.display; a diagram that failed for another reason than its syntax without the label "Syntax error"; the
    // colour scheme button in the palette of preview.css (the reader's own stylesheet can restyle or hide it).
    private const val EXPORT_STYLESHEET =
        """
.math-rendered.display {
    display: block;
    margin: 0 0 16px 0;
    overflow-x: auto;
    overflow-y: hidden;
}

pre.mermaid.error.failed::before {
    display: none;
}

body.dark .diagram-light,
body:not(.dark) .diagram-dark {
    display: none;
}

.diagram {
    margin: 0 0 16px 0;
    padding: 16px;
    overflow: auto;
    text-align: center;
}

.diagram svg {
    max-width: 100%;
    height: auto;
}

body.standalone {
    padding-right: 56px;
}

.theme-toggle {
    position: fixed;
    top: 12px;
    right: 12px;
    width: 32px;
    height: 32px;
    padding: 0;
    border: 1px solid #d1d9e0;
    border-radius: 50%;
    background: #ffffff;
    color: #1f2328;
    font-size: 16px;
    line-height: 30px;
    cursor: pointer;
}

body.dark .theme-toggle {
    background: #2b2b2b;
    border-color: #3d444d;
    color: #d1d7e0;
}

.theme-toggle:focus-visible {
    outline: 2px solid #4493f8;
    outline-offset: 2px;
}

@media print {
    .theme-toggle {
        display: none;
    }
}
"""

    private fun sourceLine(
        node: Node,
        attributes: MutableMap<String, String>,
    ) {
        if (node !is Block) return
        node.sourceSpans.firstOrNull()?.let { attributes["data-line"] = it.lineIndex.toString() }
    }

    /**
     * Fenced code and front matter, highlighted like the code views when the language is known; fences that [fences]
     * draw are left to them, their errors' lines called [label].
     */
    private class FencedCodeRenderer(
        private val context: HtmlNodeRendererContext,
        private val fences: FenceSessions?,
        private val label: String,
        private val highlighters: (String) -> SyntaxHighlighter?,
    ) : NodeRenderer {
        private val html = context.writer

        override fun getNodeTypes(): Set<Class<out Node>> =
            setOf(FencedCodeBlock::class.java, FrontMatterBlock::class.java)

        override fun render(node: Node) {
            if (node is FrontMatterBlock) {
                writeCode(node, node.language, node.literal, mapOf("class" to "front-matter"))
                return
            }
            val block = node as FencedCodeBlock
            val language = fenceLanguage(block.info.orEmpty())
            val code = block.literal
            if (language == "mermaid") {
                html.line()
                val attributes = mapOf("class" to "mermaid", "data-source" to code)
                html.tag("pre", context.extendAttributes(block, "pre", attributes))
                html.text(code)
                html.tag("/pre")
                html.line()
                return
            }
            if (fences != null) {
                // The fence's opening line, 0-based; its first content line is two further on in 1-based numbering.
                val line = block.sourceSpans.first().lineIndex
                val fence = FenceBlock(language, code, line, line + 2, label)
                val session = fences.sessionFor(fence)
                if (session != null) {
                    html.line()
                    html.raw(session.placeholder(fence))
                    html.line()
                    return
                }
            }
            if (language == "math") {
                html.line()
                html.tag("div", context.extendAttributes(block, "div", mapOf("class" to "math display")))
                html.text(code.trimEnd())
                html.tag("/div")
                html.line()
                return
            }
            writeCode(block, language, code, emptyMap())
        }

        private fun writeCode(
            node: Node,
            language: String,
            code: String,
            preAttributes: Map<String, String>,
        ) {
            val highlighter = if (language.isEmpty()) null else highlighters(language)
            html.line()
            html.tag("pre", context.extendAttributes(node, "pre", preAttributes))
            val codeClass = if (language.isEmpty()) emptyMap() else mapOf("class" to "language-$language")
            html.tag("code", context.extendAttributes(node, "code", codeClass))
            writeHighlighted(code, highlighter, html::text) { token, styleClass ->
                html.tag("span", mapOf("class" to styleClass))
                html.text(token)
                html.tag("/span")
            }
            html.tag("/code")
            html.tag("/pre")
            html.line()
        }
    }
}
