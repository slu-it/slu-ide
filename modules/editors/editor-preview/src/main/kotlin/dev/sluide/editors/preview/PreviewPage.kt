package dev.sluide.editors.preview

import org.jsoup.nodes.Element
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * The frame of every preview page built from a body and the [PageAsset]s it needs (ADR 0203, "Page frame order"): the
 * previews' stylesheet, then the owners' stylesheets; the previews' script (which sets `window.sluide`), then the text
 * marks' script, then the owners' scripts (which extend `window.sluide`), then their init calls, each in a script
 * element of its own. Each page declares what it needs, so a page loads a library only when it uses it.
 */
object PreviewPage {
    /** The stylesheet every page has first. */
    val STYLESHEET = PageAsset("/dev/sluide/editors/preview/preview.css", PageAsset.Kind.STYLE)

    /** The script every page has first: it sets `window.sluide`, which the other scripts extend. */
    val SCRIPT = PageAsset("/dev/sluide/editors/preview/preview.js", PageAsset.Kind.SCRIPT)

    /**
     * The page of [body] (its content, classes and other attributes, `dark` added if [dark]) with [assets] in the
     * frame's order, each once, the script of `TextMarks` with [textMarks], a [title] and [extraStyles] after all other
     * styles.
     */
    fun render(
        body: Element,
        dark: Boolean,
        assets: List<PageAsset> = emptyList(),
        textMarks: Boolean = false,
        title: String? = null,
        extraStyles: List<String> = emptyList(),
    ): String {
        val scripts = assets.distinct().filter { it.kind == PageAsset.Kind.SCRIPT }
        val all =
            listOf(SCRIPT.text()) +
                (if (textMarks) listOf(TextMarks.SCRIPT) else emptyList()) +
                scripts.map { it.text() } +
                scripts.mapNotNull { it.init }
        return HtmlPage.render(dark, styles(assets) + extraStyles, all, body.classNames(), title, attributes(body)) {
            append(body.html())
        }
    }

    /**
     * The page [render] makes of the same arguments as a [BuiltPage] ([Preview.build]), with [problem]: its frame
     * names the assets in their order, the text marks, the title, the extra styles and the body's classes (but `dark`)
     * and other attributes, so that pages that differ only in their body content have equal frames. Any thread.
     */
    fun built(
        body: Element,
        dark: Boolean,
        assets: List<PageAsset> = emptyList(),
        textMarks: Boolean = false,
        title: String? = null,
        extraStyles: List<String> = emptyList(),
        problem: String? = null,
    ): BuiltPage {
        val distinct = assets.distinct()
        val groups =
            listOf(
                distinct.filter { it.kind == PageAsset.Kind.STYLE }.map { it.resource },
                distinct.filter { it.kind == PageAsset.Kind.SCRIPT }.flatMap { listOf(it.resource, it.init.orEmpty()) },
                listOf(textMarks.toString()),
                listOfNotNull(title),
                extraStyles,
                body.classNames().filter { it != "dark" },
                attributes(body).flatMap { (name, value) -> listOf(name, value) },
            )
        // Each group after a `;`, each part after its length, so that no two frames make the same string.
        val frame =
            buildString {
                for (group in groups) {
                    append(';')
                    for (part in group) append(part.length).append(':').append(part)
                }
            }
        return BuiltPage(render(body, dark, assets, textMarks, title, extraStyles), frame, body.html(), problem)
    }

    /**
     * A page of [body] for a browser (an export): class `standalone`, only the stylesheets of [assets], then [styles],
     * and [script] as its only script (none: the page has no script element); it has no theme of its own (the script decides).
     */
    fun standalone(
        body: Element,
        assets: List<PageAsset>,
        title: String?,
        styles: List<String>,
        script: String?,
    ): String =
        HtmlPage.render(
            false,
            styles(assets) + styles,
            listOfNotNull(script),
            listOf("standalone") + body.classNames(),
            title,
        ) {
            append(body.html())
        }

    /** The attributes of [body] but its classes, such as the description of its zoom (`data-zoom-…`, `preview.js`). */
    private fun attributes(body: Element): Map<String, String> =
        buildMap {
            for (attribute in body.attributes()) if (attribute.key != "class") put(attribute.key, attribute.value)
        }

    /** The text of every stylesheet of [assets], each once, after the previews' own; a stylesheet has no init call. */
    private fun styles(assets: List<PageAsset>): List<String> {
        val styles = assets.distinct().filter { it.kind == PageAsset.Kind.STYLE }
        for (style in styles) require(style.init == null) { "a stylesheet has no init call: ${style.resource}" }
        return listOf(STYLESHEET.text()) + styles.map { it.text() }
    }
}

/** The texts of page assets as [read] gives them, each read once (Mermaid's is 3.5 MB). */
internal class AssetTexts(
    private val read: (PageAsset) -> String,
) {
    private val texts = ConcurrentHashMap<String, String>()

    fun get(asset: PageAsset): String = texts.computeIfAbsent(asset.resource) { read(asset) }

    /** Forgets what was read, so that the next [get] reads again (tests: the cache outlives a test). */
    fun clear() = texts.clear()
}

/** The texts of every page's assets. */
internal val assetTexts = AssetTexts(::readAsset)

/** The text of this asset's resource ([readAsset]), read once. */
fun PageAsset.text(): String = assetTexts.get(this)

/**
 * The text of [asset]'s resource. A stylesheet's fonts are inlined, since a page loaded from a string cannot reference
 * files in the jar: a `src` list that starts with a woff2 font (KaTeX's) becomes its woff font beside it as a `data:`
 * URI; the woff2 and the other sources are dropped, as JavaFX's WebKit fails to load woff2 from `data:` URIs.
 */
internal fun readAsset(asset: PageAsset): String {
    val text = HtmlPage.resource(asset.resource)
    return if (asset.kind == PageAsset.Kind.STYLE) inlineFonts(text, asset.resource.substringBeforeLast('/')) else text
}

/** `src:url(X.woff2) format("woff2"),url(X.woff) …` up to the end of the declaration; X is group 1. */
private val FONT_SOURCES = Regex("""src:url\(([\w/-]+)\.woff2\)[^;}]*""")

private fun inlineFonts(
    css: String,
    folder: String,
) = FONT_SOURCES.replace(css) { match ->
    val path = "$folder/${match.groupValues[1]}.woff"
    val bytes =
        checkNotNull(
            PreviewPage::class.java.getResourceAsStream(path),
        ) { "missing $path" }.use { it.readBytes() }
    "src:url(data:font/woff;base64,${Base64.getEncoder().encodeToString(bytes)}) format(\"woff\")"
}
