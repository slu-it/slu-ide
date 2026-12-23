package javafx.scene.input

import com.sun.javafx.tk.TKClipboard
import com.sun.javafx.tk.Toolkit

/**
 * A [Dragboard] with [content] that can be copied, moved and linked, as a drag from another application, for firing
 * `DragEvent`s at a node: its constructor is package-private, hence this class in JavaFX's own package (the test
 * classpath does not seal it). Needs the toolkit, so only in UI tests.
 */
object TestDragboards {
    fun of(content: Map<DataFormat, Any>): Dragboard {
        val clipboard = Toolkit.getToolkit().createLocalClipboard()
        val dragged =
            object : TKClipboard by clipboard {
                override fun getTransferModes(): Set<TransferMode> = TransferMode.entries.toSet()
            }
        return Dragboard.createDragboard(dragged).also { it.setContent(content) }
    }
}
