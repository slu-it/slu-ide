package dev.sluide.editors.intelligence.navigation

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.binding.DocumentBinding
import dev.sluide.editors.intelligence.binding.SourcePosition
import java.nio.file.Path

/**
 * The list of places of one editor, shared by go to definition and find usages (ADR 0146; of a bound editor, or of one
 * with a symbol source, ADR 0201): a note, a list waiting for its answer, or the places to choose from, whose line
 * texts come from the [editor] for its own [file] and from disk off the FX thread for others ([LineReader]). Taking one
 * [jump]s there. FX thread.
 */
internal class TargetChooser(
    private val editor: ExtensibleCodeEditor,
    private val file: () -> Path,
    private val jump: (SourcePosition) -> Unit,
    private val view: TargetView,
    private val lines: LineReader,
) : AutoCloseable {
    /** The list of [binding]'s editor, whose jumps go through the window's [navigation] ([Navigation.jump]). */
    constructor(
        binding: DocumentBinding,
        navigation: Navigation,
        view: TargetView,
        lines: LineReader,
    ) : this(binding.editor, { binding.file }, { navigation.jump(binding, it) }, view, lines)

    /** Told when the list hid, by any cause: the request on its way is not wanted any more. */
    var onHidden: () -> Unit = {}

    private var reading: AutoCloseable? = null

    /** The place the view was last told to preview; `null` while it shows none. */
    private var previewed: SourcePosition? = null

    init {
        view.onChoose = { target -> jump(target.position) }
        view.onSelected = { target ->
            val position = target?.position
            // Not again for the same place: the line texts' update, or a reselect, must not reload the preview and
            // scroll it back after the user scrolled it.
            if (position != previewed) {
                previewed = position
                view.preview(position)
            }
        }
        view.onHidden = {
            stopReading()
            onHidden()
        }
    }

    /** Whether the list or a note shows. */
    val isShowing: Boolean get() = view.isShowing

    /** Shows [text] at [range] until the next key or click. */
    fun note(
        range: IntRange,
        text: String,
    ) {
        stopReading()
        view.show(range, emptyList(), text, note = true)
    }

    /** Shows an empty list saying [text] at [range] while the answer is on its way. */
    fun waiting(
        range: IntRange,
        text: String,
    ) {
        stopReading()
        view.show(range, emptyList(), text)
    }

    /** Offers [positions] at [range], in this order; their line texts follow as they are read. */
    fun choose(
        range: IntRange,
        positions: List<SourcePosition>,
    ) {
        stopReading()
        // Items come only from here: a new list previews its first place also if the old one showed it.
        previewed = null
        val targets = positions.map { NavigationTarget(it, ownLine(it)) }
        view.show(range, targets, "No results")
        val unread = targets.filter { it.lineText == null }.map { it.position }
        if (unread.isEmpty()) return
        reading =
            lines.read(unread) { texts ->
                reading = null
                if (view.isShowing) view.update(targets.map { it.copy(lineText = it.lineText ?: texts[it.position]) })
            }
    }

    fun hide() = view.hide()

    override fun close() {
        stopReading()
        view.close()
    }

    /** The trimmed text of [position]'s line if it is in the editor's own file (unsaved changes included). */
    private fun ownLine(position: SourcePosition): String? {
        if (!sameFile(position.file, file()) || position.line !in 0 until editor.lineCount) return null
        return editor.lineText(position.line).trim()
    }

    private fun stopReading() {
        reading?.close()
        reading = null
    }
}
