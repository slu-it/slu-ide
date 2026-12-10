package dev.sluide.editors.asciidoc.engine

import dev.sluide.editors.intelligence.SourceSeverity
import java.nio.file.Path

/**
 * Converts AsciiDoc text to HTML with Asciidoctor (ADR 0210). One engine serves the whole app; it starts in the
 * background when the first caller needs it, not at app start.
 */
internal interface AsciidocConversions {
    /** Whether [convert] can run now: the engine started without failing and is not closed. Any thread. */
    val ready: Boolean

    /**
     * Starts the engine on the daemon thread `asciidoctor-start`; later calls, and calls after `close()`, do nothing.
     * Any thread.
     */
    fun start()

    /**
     * Starts the engine if needed and runs [callback] once on the FX thread when the engine is ready or failed to
     * start; at once (still through `Platform.runLater`) when that already happened. After `close()` it does
     * nothing: [callback] never runs. Any thread.
     */
    fun whenReady(callback: () -> Unit)

    /**
     * Starts the engine if needed and waits until it is ready, asking [cancelled] at least every 100 ms. True when
     * the engine is ready; false when [cancelled] said so first, the engine failed to start or was closed, or the
     * waiting thread was interrupted (its interrupt flag is set again). Never on the FX thread
     * (`IllegalStateException` there).
     */
    fun awaitReady(cancelled: () -> Boolean): Boolean

    /**
     * Converts [text], the content of [file], with includes confined to [root]. Any thread except the FX thread
     * (`IllegalStateException` there), several at once. Never fails on the text: a document Asciidoctor cannot
     * convert gives a result that says so. Throws [EngineNotReady] while the engine is starting or not started, and
     * `IllegalStateException` (with the cause) when it failed to start or is closed.
     */
    @Throws(EngineNotReady::class)
    fun convert(
        text: String,
        file: Path,
        root: Path,
    ): AsciidocResult
}

/** The engine has not finished starting yet; [AsciidocConversions.whenReady] tells when it has. */
internal class EngineNotReady : Exception("Asciidoctor is still starting")

/** One conversion. Lines are 0-based and count the lines of the converted file. */
internal data class AsciidocResult(
    /**
     * The embedded HTML (no `<html>` frame) with the document title as `<h1>`, not sanitised. Blocks carry their
     * source line as `data-line`; a block from an include carries the line of the outermost `include::`, so lines
     * never decrease in page order. Table cells, `dt` and `dd` carry none.
     */
    val body: String,
    /** The diagram blocks, in page order; each stands in [body] as `<pre data-asciidoc-diagram>`. */
    val diagrams: List<DiagramBlock>,
    /**
     * The files the includes named inside the root, read or missing, also nested ones: real paths, a missing file's
     * under the root's real path.
     */
    val included: Set<Path>,
    val problems: List<AsciidocProblem>,
    /** Every id of the document's catalog with its line; an id from an include sits on the `include::` line. */
    val anchors: Map<String, Int>,
    /** The document title as plain text, null without one. */
    val title: String?,
    /**
     * The document's `:stylesheet:` as Asciidoctor resolved it (set in the header or an include), null when the
     * document sets none; Asciidoctor's own default is not reported. A path or URL, not checked in any way.
     */
    val stylesheet: String?,
    /** The `:stylesdir:` the [stylesheet] is relative to; `.` when the document sets none, null without a [stylesheet]. */
    val stylesdir: String?,
    /**
     * The document's `:imagesdir:` as Asciidoctor resolved it (set in the header or an include), null when the
     * document sets none. A path or URL, not checked in any way; the folder `image:` targets are relative to.
     */
    val imagesdir: String?,
)

/**
 * A PlantUML or Mermaid block. [language] is `plantuml`, `puml` or `mermaid`; [line] is the block's opening delimiter
 * line, or its first line for a paragraph form (`[source,mermaid]` before the code, an indented literal), and
 * [firstContentLine] the line its [code] starts on: the line after the delimiter, or [line] for a paragraph. An
 * included block has the `include::` line as both.
 */
internal data class DiagramBlock(
    val language: String,
    val code: String,
    val line: Int,
    val firstContentLine: Int,
)

/** An Asciidoctor warning or error; [line] is null when no line of the text fits it. */
internal data class AsciidocProblem(
    val line: Int?,
    val severity: SourceSeverity,
    val message: String,
)
