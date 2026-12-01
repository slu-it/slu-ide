package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.AttachedSource
import dev.sluide.editors.intelligence.COPY_KEY_PATH_KEYS
import dev.sluide.editors.intelligence.GO_TO_KEY_PATH_KEYS
import dev.sluide.editors.intelligence.KeyPathCrumb
import dev.sluide.editors.intelligence.KeyPathSource
import dev.sluide.editors.intelligence.binding.SourcePosition
import dev.sluide.editors.intelligence.ui.CaretNote
import dev.sluide.editors.intelligence.ui.fxDelay
import javafx.application.Platform
import javafx.scene.Node
import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import java.util.concurrent.Executor
import kotlin.time.Duration

/**
 * The key paths of an editor no language server serves, from a [KeyPathSource] (ADR 0197): the path of the value at
 * the caret as a status item below the text ([KeyPathEditor]), found by editor in [KeyPathEditors]. FX thread.
 *
 * @param executor runs each indexing; a virtual thread per run by default.
 * @param dispatch brings a result, and each caret move, back to the FX thread.
 * @param schedule runs the indexing again after the delay since the last change (`sourceDelay`).
 * @param clipboard takes the text a copy puts on the clipboard.
 * @param status makes what shows the path for an editor, given what a crumb's click and the item's menu call.
 */
internal class KeyPathFeature(
    private val executor: Executor = Executor { Thread.ofVirtual().name("key-path-source").start(it) },
    private val dispatch: (Runnable) -> Unit = Platform::runLater,
    private val schedule: (Duration, () -> Unit) -> AutoCloseable = ::fxDelay,
    private val clipboard: (String) -> Unit = ::copyToSystemClipboard,
    private val status: (
        ExtensibleCodeEditor,
        jump: (KeyPathCrumb) -> Unit,
        menu: (screenX: Double, screenY: Double) -> Unit,
    ) -> KeyPathStatus = ::KeyPathStatusItem,
) {
    /** The key path handles of this window's editors, for the Navigate menu's Go to Path. */
    internal val navigations = KeyPathNavigations()

    /**
     * Shows the key paths of [source], named [name] (`JSON`), in [editor] until the handle is closed; a crumb's jump is
     * [record]ed in the window's Back/Forward history.
     */
    fun attach(
        editor: ExtensibleCodeEditor,
        name: String,
        source: KeyPathSource,
        record: (from: SourcePosition, to: SourcePosition) -> Unit,
    ): AttachedSource {
        lateinit var keyPaths: KeyPathEditor
        val item = status(editor, { keyPaths.jump(it) }, { x, y -> keyPaths.statusMenu(x, y) })
        keyPaths = KeyPathEditor(editor, name, source, executor, dispatch, schedule, record, item::show)
        val registered = KeyPathEditors.register(editor, keyPaths)
        val navigated = navigations.register(editor, keyPaths)
        // The editor's preview answers a right-click on a node with the copy submenu.
        val preview = PreviewKeyPathMenu.attach(editor, clipboard)
        val notes = CaretNote(editor)
        val field = lazy { GoToKeyPathField(editor) }
        val goTo = KeyPathGoTo(editor, keyPaths, LazyGoToView(field))
        // The status item's menu open now: closing the attachment hides it, as its items copy the old path.
        var statusMenu: ContextMenu? = null
        val showMenu = { owner: Node, items: List<MenuItem>, screenX: Double, screenY: Double ->
            statusMenu?.hide()
            statusMenu = ContextMenu().apply { this.items.setAll(items) }.also { it.show(owner, screenX, screenY) }
        }
        val actions = KeyPathActions(editor, keyPaths, clipboard, notes::show, showMenu) { goTo.open() }
        keyPaths.onStatusMenu = actions::statusMenu
        keyPaths.onGoTo = { goTo.open() }
        val keys =
            listOf(
                editor.addKeyBinding(COPY_KEY_PATH_KEYS) {
                    actions.copyDefault()
                    true
                },
                editor.addKeyBinding(GO_TO_KEY_PATH_KEYS) {
                    goTo.open(chordHeld = true)
                    true
                },
            )
        return object : AttachedSource {
            override fun fileChanged() = keyPaths.runner.fileChanged()

            override fun menuItems() = actions.menuItems()

            override fun close() {
                statusMenu?.hide()
                keys.forEach { it.close() }
                if (field.isInitialized()) field.value.close()
                notes.close()
                preview.close()
                navigated.close()
                registered.close()
                keyPaths.close()
                item.close()
            }
        }
    }
}
