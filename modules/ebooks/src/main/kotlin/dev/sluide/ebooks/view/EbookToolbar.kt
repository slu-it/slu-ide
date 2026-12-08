package dev.sluide.ebooks.view

import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.editors.core.cutAtWidth
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.ToggleButton
import javafx.scene.control.Tooltip
import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.javafx.FontIcon
import org.kordamp.ikonli.materialdesign2.MaterialDesignB
import org.kordamp.ikonli.materialdesign2.MaterialDesignC
import org.kordamp.ikonli.materialdesign2.MaterialDesignF

/** The widest progress text the label makes room for ("Chapter title · 100 %"); a longer one gets an ellipsis. */
private const val WIDEST_PROGRESS = "A chapter title of this length · 100 %"

/**
 * The toolbar above the book as feature groups (ADR 0165, ADR 0207). Leading: Contents; Previous and Next (large
 * books only, a group that takes no room otherwise); Read Aloud ([showReadAloud]). Trailing: progress, Book Style, the
 * document zoom (a menu while the toolbar is narrow), Search ([addSearchToggle]). No control is focus-traversable.
 */
internal class EbookToolbar(
    zoom: Node,
    compactZoom: Node,
) {
    val contents = toggle(MaterialDesignF.FORMAT_LIST_BULLETED, "Contents").apply { isSelected = true }
    val previous = button(MaterialDesignC.CHEVRON_LEFT, "Previous Chapter")
    val next = button(MaterialDesignC.CHEVRON_RIGHT, "Next Chapter")
    val progress =
        Label().apply {
            styleClass += "ebook-progress"
            cutAtWidth(WIDEST_PROGRESS)
        }
    val bookStyle = toggle(MaterialDesignB.BOOK_OPEN_PAGE_VARIANT, "Book Style (the book's own formatting)")
    val node = WrappingToolbar()
    private var readAloud: Node? = null

    init {
        node.styleClass += "ebook-toolbar"
        previous.isVisible = false
        previous.isManaged = false
        next.isVisible = false
        next.isManaged = false
        node.leading.setAll(ToolbarGroup(listOf(contents)), ToolbarGroup(listOf(previous, next)))
        node.trailing.setAll(
            ToolbarGroup(listOf(progress)),
            ToolbarGroup(listOf(bookStyle)),
            ToolbarGroup(listOf(zoom), listOf(compactZoom), ToolbarGroup.Rank.ZOOM),
        )
    }

    /** Puts Read Aloud's [controls] after the chapter buttons, in place of earlier ones. */
    fun showReadAloud(controls: Node) {
        readAloud?.let { node.leading.remove(it) }
        val group = controls as? ToolbarGroup ?: ToolbarGroup(listOf(controls))
        readAloud = group
        node.leading.add(group)
    }

    /** Puts the search's [toggle] in a group of its own, last in the trailing groups. */
    fun addSearchToggle(toggle: Node) {
        node.trailing.add(ToolbarGroup(listOf(toggle)))
    }

    /** Shows Previous and Next for a large book, which is shown one chapter at a time. */
    fun showChapterButtons(show: Boolean) {
        for (button in listOf(previous, next)) {
            button.isVisible = show
            button.isManaged = show
        }
    }

    private fun toggle(
        icon: Ikon,
        tip: String,
    ) = ToggleButton(null, FontIcon(icon)).apply {
        isFocusTraversable = false
        tooltip = Tooltip(tip)
        styleClass += "ebook-button"
    }

    private fun button(
        icon: Ikon,
        tip: String,
    ) = Button(null, FontIcon(icon)).apply {
        isFocusTraversable = false
        tooltip = Tooltip(tip)
        styleClass += "ebook-button"
    }
}
