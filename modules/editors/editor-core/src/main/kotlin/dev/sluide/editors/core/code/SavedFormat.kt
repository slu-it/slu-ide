package dev.sluide.editors.core.code

import dev.sluide.textediting.LineEnding
import dev.sluide.textediting.TextEncoding
import javafx.beans.value.ObservableBooleanValue

/**
 * How a [CodeView] writes its file: the [FileEncoding] (ADR 0098) and the [LineEnding] it was read with, which the
 * text itself, held with `\n` only, does not carry. FX thread.
 */
internal class SavedFormat {
    private val fileEncoding = FileEncoding(TextEncoding.UTF_8)

    /** The ending [encode] writes. */
    var lineEnding: LineEnding = LineEnding.LF
        private set

    /** The encoding [encode] writes. */
    val textEncoding: TextEncoding get() = fileEncoding.encoding

    /** Whether the format was changed and not saved since, so that the view has unsaved changes. */
    val converting: ObservableBooleanValue get() = fileEncoding.converting

    /** Whether to offer converting the file to UTF-8: it is Windows-1252 and not converted yet. */
    val encodingConvertible: Boolean get() = fileEncoding.convertible

    /** Saves in UTF-8 from now on; the view has unsaved changes until then. */
    fun convertEncoding() = fileEncoding.convert()

    /**
     * The file was read again: [raw] is its content with its line endings, [encoding] the one it decodes in (`null`:
     * none, so it is not saved); a pending conversion is dropped with the text it was for.
     */
    fun read(
        raw: String,
        encoding: TextEncoding?,
    ) {
        adoptLineEnding(raw)
        fileEncoding.read(encoding)
    }

    /**
     * The file on disk still has the saved text, [raw] with its endings, in [encoding]; the ending follows it, the
     * encoding too if [encodingFollows] (not while the user kept their text over the file).
     */
    fun unchanged(
        raw: String,
        encoding: TextEncoding?,
        encodingFollows: Boolean,
    ) {
        adoptLineEnding(raw)
        if (encodingFollows) fileEncoding.unchanged(encoding)
    }

    /** The file was saved in this format. */
    fun saved() = fileEncoding.saved()

    /** [text], held with `\n` line breaks, as the bytes of the file; an [java.io.IOException] if it cannot be stored. */
    fun encode(text: String): ByteArray = fileEncoding.encode(lineEnding.restore(text))

    /** Takes the line ending of [raw], the file's content, unless it has no line break to tell. */
    private fun adoptLineEnding(raw: String) {
        if (raw.any { it == '\n' || it == '\r' }) lineEnding = LineEnding.of(raw)
    }
}
