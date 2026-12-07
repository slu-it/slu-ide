package dev.sluide.editors.markdown.editing.images

import dev.sluide.clipboardimages.ClipboardImage
import dev.sluide.clipboardimages.UnreadableClipboardImage
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.SourceChoice
import javafx.stage.Window
import java.nio.file.Path

internal class FakeClipboard(
    var text: Boolean = false,
    var image: Boolean = false,
    var unreadable: Boolean = false,
) : ImageClipboard {
    override fun hasText() = text

    override fun hasImage() = image

    override fun image(): ClipboardImage? {
        if (unreadable) throw UnreadableClipboardImage()
        return if (image) ClipboardImage(1, 1, intArrayOf(0xFF336699.toInt())) else null
    }
}

internal class FakeDialogs : ImageDialogs {
    var target: ((PasteDefaults, (String, String) -> TargetResult) -> PasteTarget?)? = null
    var file: Path? = null
    val asked = mutableListOf<PasteDefaults>()
    val browsed = mutableListOf<Path>()
    val errors = mutableListOf<String>()
    val infos = mutableListOf<String>()

    /** The owner each call got. */
    val owners = mutableListOf<Window?>()

    override fun askPasteTarget(
        owner: Window?,
        defaults: PasteDefaults,
        resolve: (name: String, folderText: String) -> TargetResult,
    ): PasteTarget? {
        owners.add(owner)
        asked.add(defaults)
        return target?.invoke(defaults, resolve)
    }

    override fun chooseImageFile(
        owner: Window?,
        initialFolder: Path,
    ): Path? {
        owners.add(owner)
        browsed.add(initialFolder)
        return file
    }

    override fun showError(
        owner: Window?,
        message: String,
    ) {
        owners.add(owner)
        errors += message
    }

    override fun showInfo(
        owner: Window?,
        message: String,
    ) {
        owners.add(owner)
        infos += message
    }
}

/** Runs work at once, or when [flush] is called with [hold] set; a cancelled run skips its [done] like the real one. */
internal class FakeBackground : Background {
    var hold = false

    /** Runs the work at once but the result only on [flush]. */
    var holdDone = false
    var cancelled = false
    val names = mutableListOf<String>()

    /** What each run's work returned. */
    val results = mutableListOf<Any?>()
    private val pending = mutableListOf<() -> Unit>()

    override fun <T> run(
        name: String,
        cancellable: Boolean,
        work: (cancelled: () -> Boolean) -> T,
        finished: () -> Unit,
        done: (T) -> Unit,
    ) {
        names += name
        val job = {
            val result = work { cancelled }
            results.add(result)
            val end = {
                if (!(cancellable && cancelled)) done(result)
                finished()
            }
            if (holdDone) pending += end else end()
        }
        if (hold) pending += job else job()
    }

    fun flush() {
        while (pending.isNotEmpty()) pending.removeAt(0)()
    }
}

internal class ChooserCall(
    val choices: List<SourceChoice>,
    val placeholder: String,
    val onChoose: (Int) -> Unit,
)

internal class FakeChooser {
    val calls = mutableListOf<ChooserCall>()

    val popup: ChoicePopup = { _: ExtensibleCodeEditor, choices, _, placeholder, onChoose ->
        calls += ChooserCall(choices, placeholder, onChoose)
    }
}
