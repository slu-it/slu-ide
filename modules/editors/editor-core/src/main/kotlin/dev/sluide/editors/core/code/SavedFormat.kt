package dev.sluide.editors.core.code

import dev.sluide.textediting.LineEnding
import dev.sluide.textediting.TextEncoding
import javafx.beans.property.ReadOnlyBooleanWrapper
import javafx.beans.property.ReadOnlyObjectProperty
import javafx.beans.property.ReadOnlyObjectWrapper
import javafx.beans.value.ObservableBooleanValue

/**
 * How a [CodeView] writes its file: the [FileEncoding] (ADR 0098) and the [LineEnding] it was read with, which the
 * text itself, held with `\n` only, does not carry. Either can be converted, which stays pending (the view has unsaved
 * changes) until the next save or until the file is read again. FX thread.
 */
internal class SavedFormat {
    private val fileEncoding = FileEncoding(TextEncoding.UTF_8)

    /** The ending of the file on disk, as last read or saved. */
    private var diskEnding = LineEnding.LF

    private val encodingWrapper = ReadOnlyObjectWrapper<TextEncoding?>(TextEncoding.UTF_8)
    private val endingWrapper = ReadOnlyObjectWrapper(LineEnding.LF)
    private val endingConverting = ReadOnlyBooleanWrapper(false)

    /** Whether the file has an encoding at all: not when it shows replacement characters. */
    private var valid = true

    /** The ending [encode] writes. */
    val lineEnding: LineEnding get() = endingWrapper.get()

    /** The encoding [encode] writes. */
    val textEncoding: TextEncoding get() = fileEncoding.encoding

    /** The encoding [encode] writes, `null` if the file is none (it is shown read-only); for the status line. */
    val encodingProperty: ReadOnlyObjectProperty<TextEncoding?> = encodingWrapper.readOnlyProperty

    /** The ending [encode] writes, for the status line. */
    val lineEndingProperty: ReadOnlyObjectProperty<LineEnding> = endingWrapper.readOnlyProperty

    /** Whether the format was converted and not saved since, so that the view has unsaved changes. */
    val converting: ObservableBooleanValue = fileEncoding.converting.or(endingConverting.readOnlyProperty)

    /** Whether to offer converting the file to UTF-8: it is Windows-1252 and not converted yet. */
    val encodingConvertible: Boolean get() = fileEncoding.convertible

    /** The ending [convertLineEnding] changes to: CRLF for an LF file, else LF. */
    val lineEndingTarget: LineEnding get() = if (lineEnding == LineEnding.LF) LineEnding.CRLF else LineEnding.LF

    /** Saves in UTF-8 from now on; the view has unsaved changes until then. */
    fun convertEncoding() {
        fileEncoding.convert()
        showEncoding()
    }

    /** Writes [lineEndingTarget] from now on; the view has unsaved changes until then (not if it is the file's). */
    fun convertLineEnding() {
        endingWrapper.set(lineEndingTarget)
        showPendingEnding()
    }

    /**
     * The file was read again: [raw] is its content with its line endings, [encoding] the one it decodes in (`null`:
     * none, so it is not saved); a pending conversion is dropped with the text it was for.
     */
    fun read(
        raw: String,
        encoding: TextEncoding?,
    ) {
        noteDiskEnding(raw)
        endingWrapper.set(diskEnding)
        showPendingEnding()
        fileEncoding.read(encoding)
        valid = encoding != null
        showEncoding()
    }

    /**
     * The file on disk still has the saved text, [raw] with its endings, in [encoding]; the ending follows it, the
     * encoding too if [encodingFollows] (not while the user kept their text over the file). A pending line ending
     * conversion stays, and so does a file having no encoding: only [read] decides that, as the view is read-only.
     */
    fun unchanged(
        raw: String,
        encoding: TextEncoding?,
        encodingFollows: Boolean,
    ) {
        val pending = endingConverting.get()
        noteDiskEnding(raw)
        if (!pending) endingWrapper.set(diskEnding)
        showPendingEnding()
        if (encodingFollows) {
            fileEncoding.unchanged(encoding)
            showEncoding()
        }
    }

    /** The file was saved in this format. */
    fun saved() {
        fileEncoding.saved()
        diskEnding = lineEnding
        showPendingEnding()
    }

    /** [text], held with `\n` line breaks, as the bytes of the file; an [java.io.IOException] if it cannot be stored. */
    fun encode(text: String): ByteArray = fileEncoding.encode(lineEnding.restore(text))

    /** Takes the line ending of [raw], the file's content, as the file's, unless it has no line break to tell. */
    private fun noteDiskEnding(raw: String) {
        if (raw.any { it == '\n' || it == '\r' }) diskEnding = LineEnding.of(raw)
    }

    private fun showPendingEnding() = endingConverting.set(lineEnding != diskEnding)

    private fun showEncoding() = encodingWrapper.set(if (valid) fileEncoding.encoding else null)
}
