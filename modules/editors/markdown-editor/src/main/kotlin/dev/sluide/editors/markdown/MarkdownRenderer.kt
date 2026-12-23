package dev.sluide.editors.markdown

import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.fenceLanguage
import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.FenceBlock
import dev.sluide.editors.preview.FenceSessions
import dev.sluide.editors.preview.FigureAssets
import dev.sluide.editors.preview.PageAsset
import dev.sluide.editors.preview.PreviewHtml
import dev.sluide.editors.preview.PreviewPage
import dev.sluide.editors.preview.writeHighlighted
import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.heading.anchor.HeadingAnchorExtension
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.node.Block
import org.commonmark.node.Code
import org.commonmark.node.Document
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Heading
import org.commonmark.node.Node
import org.commonmark.node.SourceSpan
import org.commonmark.node.Text
import org.commonmark.parser.IncludeSourceSpans
import org.commonmark.parser.Parser
import org.commonmark.renderer.NodeRenderer
import org.commonmark.renderer.html.AttributeProvider
import org.commonmark.renderer.html.HtmlNodeRendererContext
import org.commonmark.renderer.html.HtmlRenderer
import org.jsoup.nodes.Element
import java.nio.file.Path
import java.util.UUID
import dev.sluide.editors.core.frontMatter as frontMatterOf

/**
 * Renders Markdown (CommonMark with GitHub's tables, strikethrough, task lists and autolinks) to the HTML page of the
 * preview (ADR 0016):
 * - every block element carries `data-line`, its first line in the source (0-based), for scroll sync;
 * - fenced code with a known language is highlighted like the code views (`<span class="keyword">`…);
 * - front matter of a Markdown file (not of a notebook cell) is a highlighted `pre.front-matter` block (ADR 0157);
 * - math ([MarkdownMath]) is typeset by KaTeX, bundled in `vendor/katex` and only added to pages that have math;
 * - fences of a language that a [dev.sluide.editors.preview.FenceRenderer] draws (Mermaid, PlantUML) are left to the
 *   view's sessions ([FenceSessions]), whose page assets (Mermaid) a page loads only if it has such a fence;
 * - for the preview of a file, texts and inline code are `<span data-o>` runs carrying their source offsets
 *   ([SourceOffsetRenderer]), so that the page's text marks (`TextMarks`) can highlight source ranges (ADR 0166);
 * - the HTML is sanitised ([PreviewHtml]): Markdown files may contain HTML, and scripts or event handlers must not run;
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
    ): String = built(markdown, folder, highlighters, dark, fences).html

    /**
     * The page [render] gives as a [BuiltPage]: its frame names the assets, so the first formula or drawn fence of a
     * page changes it.
     */
    fun built(
        markdown: String,
        folder: Path,
        highlighters: (String) -> SyntaxHighlighter?,
        dark: Boolean = false,
        fences: FenceSessions? = null,
    ): BuiltPage {
        val body = body(markdown, folder, highlighters, frontMatter = true, sourceOffsets = true, fences)
        fences?.insert(body)
        // The figure assets always, so that the first image typed does not change the page's frame, and before the
        // fences' own: a diagram script tells the figures' one that it has drawn (ADR 0219).
        val assets = math(body) + FigureAssets.all + fences?.assets().orEmpty()
        return PreviewPage.built(body, dark, assets, textMarks = true)
    }

    /** KaTeX and its script if [body] has math. */
    private fun math(body: Element) = if (body.selectFirst(".math") != null) MathAssets.all else emptyList()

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
     * Every heading of the parsed [document] with the id the preview gives it, in document order: the ids of
     * [HeadingAnchorExtension], duplicates suffixed. The one rule for the link completion and the anchor check. Only
     * a heading's texts and code make its id, so the headings are rendered as flat copies with just these: deeply
     * nested input cannot overflow the renderer's recursion.
     */
    internal fun headingIds(document: Node): List<Pair<Heading, String>> {
        val originals = mutableListOf<Heading>()
        val flat = Document()
        document.walk { node ->
            if (node is Heading) {
                originals += node
                flat.appendChild(headingCopy(node))
                Step.OVER
            } else {
                Step.INTO
            }
        }
        val ids = mutableListOf<String>()
        // Registered after the extensions', so that the heading already has the id the extension gave it.
        HtmlRenderer
            .builder()
            .extensions(extensions)
            .attributeProviderFactory {
                AttributeProvider { node, _, attributes ->
                    if (node is Heading) ids += attributes.getValue("id")
                }
            }.build()
            .render(flat)
        return originals.zip(ids)
    }

    private fun headingCopy(original: Heading): Heading {
        val copy = Heading()
        original.walk { child ->
            when (child) {
                is Text -> copy.appendChild(Text(child.literal))
                is Code -> copy.appendChild(Code(child.literal))
            }
            Step.INTO
        }
        return copy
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
            return PreviewHtml.sanitized(rendering.render(parse(markdown, frontMatter)), folder)
        }
        // A name the file's HTML cannot know, so that only the runs end up with `data-o`.
        val attribute = "data-o-" + UUID.randomUUID().toString().replace("-", "")
        val rendering =
            rendererBuilder(fences, label, highlighters).nodeRendererFactory {
                SourceOffsetRenderer(it, markdown, attribute)
            }
        return PreviewHtml.sanitized(
            rendering.build().render(parse(markdown, frontMatter, inlines = true)),
            folder,
            attribute,
        )
    }

    /**
     * The page around [body] (sanitised content) for a browser, with its math typeset and its diagrams drawn already
     * ([MarkdownHtmlExport]): its only script follows the reader's colour scheme and adds a button to switch it, it
     * takes only the stylesheets of [assets] (what the fences of the page need), and KaTeX's stylesheet only if it has
     * typeset math (`.math-rendered`). It has a [title] and [extraStyles] after all other styles. The preview's page is
     * [built].
     */
    fun standalonePage(
        body: Element,
        title: String? = null,
        extraStyles: List<String> = emptyList(),
        assets: List<PageAsset> = emptyList(),
    ): String {
        val math =
            listOfNotNull(
                MathAssets.STYLE.takeIf { body.selectFirst(".math") != null },
                MathAssets.KATEX_STYLE.takeIf { body.selectFirst(".math-rendered") != null },
            )
        return PreviewPage.standalone(body, assets + math, title, listOf(EXPORT_STYLESHEET) + extraStyles, THEME_SCRIPT)
    }

    private val NOT_LINE_BREAK = Regex("[^\n]")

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

    // A drawn diagram in the variant of the colour scheme, laid out like pre.mermaid in mermaid.css; display math like
    // .math.display in math.css; a diagram that failed for another reason than its syntax without the label "Syntax error"; the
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
