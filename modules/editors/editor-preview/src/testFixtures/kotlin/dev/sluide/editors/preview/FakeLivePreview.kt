package dev.sluide.editors.preview

import javafx.application.Platform
import javafx.scene.web.WebEngine
import org.jsoup.Jsoup
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * A preview that follows the editor's text by [liveUpdate] and records what the view asks of it: the texts it
 * [built] (on the build thread) and [loaded], and the texts whose page the view shows ([shown]: it asks for their
 * [limitation] right before), how often it [prepared] a build and on which threads it built and prepared. Its page
 * shows the text in `<pre id="text">`, each character a run of its own source offset (`data-o`, text marks) on line 0,
 * so a double-click jumps to it; a text starting with `!` does not parse ([problemOf]): its page shows "bad: <text>" in
 * `<p id="error">`. The `<pre>`'s title holds the text whole, the page's body has the classes [classesOf] gives for the
 * text (they make its frame) and ends with [appendix]. [beforeBuild] runs first in every build on the build thread, so
 * that a test can hold or slow one. Its [exports] and Copy Formatted ([folds], [copiesFormatted], unless it [zooms])
 * record the text they are given in [exported] and [formattedTexts]; it shows the source's highlight if it
 * [mirrorsHighlights]. Its task boxes are those [taskBoxOf] gives. If it [maximizesFigures], those of its [appendix]
 * (images, blocks with `data-figure`) can be maximized.
 */
class FakeLivePreview(
    override val liveUpdate: LiveUpdate? = LiveUpdate.RELOAD,
    override val mirrorsHighlights: Boolean = false,
    override val usesRoot: Boolean = false,
    override val syncsScroll: Boolean = false,
    override val zooms: Boolean = false,
    override val offersScripts: Boolean = false,
    override val togglesTasks: Boolean = false,
    override val maximizesFigures: Boolean = false,
) : Preview {
    val built = CopyOnWriteArrayList<String>()
    val loaded = CopyOnWriteArrayList<String>()
    val shown = CopyOnWriteArrayList<String>()
    val prepared = AtomicInteger()

    /** How often the view wiped the preview. */
    val wipes = AtomicInteger()

    /** For each build and each prepare, whether it ran on the FX thread. */
    val buildsOnFx = CopyOnWriteArrayList<Boolean>()
    val preparesOnFx = CopyOnWriteArrayList<Boolean>()
    val exported = CopyOnWriteArrayList<String>()

    /** The owner window each export was chosen for. */
    val exportOwners = CopyOnWriteArrayList<Any?>()
    val formattedTexts = CopyOnWriteArrayList<String>()

    @Volatile
    var beforeBuild: (String) -> Unit = {}

    @Volatile
    var problemOf: (String) -> String? = { if (it.startsWith("!")) "bad: $it" else null }

    @Volatile
    var classesOf: (String) -> List<String> = { emptyList() }

    /** Markup after the text's `<pre>`, e.g. a `<details>` to fold. */
    @Volatile
    var appendix: String = ""

    /** The task boxes [taskBox] finds, by default none; asked on the FX thread. */
    @Volatile
    var taskBoxOf: (text: String, line: Int) -> TaskBox? = { _, _ -> null }

    /** What [onProblem] was given; call it on the FX thread. */
    var report: ((String?) -> Unit)? = null
        private set

    override val jumpsToSource get() = true

    // A page whose scripts may be off cannot use ours (HtmlPreview).
    override val hasOwnScript get() = !offersScripts

    // A zooming preview or one with scripts cannot fold (requireCompatible).
    override val folds get() = !zooms && !offersScripts

    override val copiesFormatted get() = folds

    override fun taskBox(
        text: String,
        line: Int,
    ): TaskBox? = taskBoxOf(text, line)

    override fun wipe() {
        wipes.incrementAndGet()
    }

    override fun formatted(text: String): Formatted = Formatted.Text(text).also { formattedTexts += text }

    override val exports: List<FileExport> =
        listOf(
            object : FileExport {
                override val label = "Text"

                override fun target(file: Path): Path = file.resolveSibling("${file.fileName}.txt")

                override fun choose(
                    file: Path,
                    owner: javafx.stage.Window?,
                    text: String,
                ) = java.util.concurrent.CompletableFuture
                    .completedFuture<FileExport?>(null)
                    .also {
                        exported += text
                        exportOwners += owner
                    }

                override fun write(
                    file: Path,
                    text: String,
                    target: Path,
                ) = emptyList<String>()
            },
        )

    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ) {
        loaded += text
        engine.loadPage(page(text, dark).html)
    }

    override fun build(
        text: String,
        file: Path,
        dark: Boolean,
        root: Path,
        state: Any?,
    ): BuiltPage {
        buildsOnFx += Platform.isFxApplicationThread()
        beforeBuild(text)
        built += text
        return page(text, dark)
    }

    override fun prepare(engine: WebEngine): Any? {
        preparesOnFx += Platform.isFxApplicationThread()
        return prepared.incrementAndGet()
    }

    override fun limitation(text: String): String? {
        shown += text
        return null
    }

    override fun onProblem(report: (String?) -> Unit) {
        this.report = report
    }

    private fun page(
        text: String,
        dark: Boolean,
    ): BuiltPage {
        val problem = problemOf(text)
        val runs = text.withIndex().joinToString("") { (i, c) -> "<span data-o=\"$i\">${HtmlPage.escape("$c")}</span>" }
        // Parsed, so that jsoup's pools of the build thread hold the text, as a real preview's parser leaves them.
        val body =
            Jsoup
                .parse(
                    if (problem != null) {
                        "<p id=\"error\">${HtmlPage.escape(problem)}</p>"
                    } else {
                        // The text whole in an attribute too, as a real page's parser meets it in one piece.
                        "<pre id=\"text\" title=\"${HtmlPage.escape(text)}\" data-line=\"0\" " +
                            "style=\"font: 40px monospace\">$runs</pre>$appendix"
                    },
                ).body()
        classesOf(text).forEach(body::addClass)
        val assets = if (maximizesFigures) FigureAssets.all else emptyList()
        return PreviewPage.built(body, dark, assets, textMarks = true, problem = problem)
    }
}
