package dev.sluide.editors.intelligence.navigation

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.intelligence.NavigationHistory
import dev.sluide.editors.intelligence.binding.DocumentBinding
import dev.sluide.editors.intelligence.binding.SourcePosition
import dev.sluide.languageservers.ServerState
import dev.sluide.textediting.TextPosition
import org.eclipse.lsp4j.Position
import java.nio.file.Path

internal const val DEFINITION = "textDocument/definition"
internal const val REFERENCES = "textDocument/references"
internal const val DOCUMENT_HIGHLIGHT = "textDocument/documentHighlight"

/** What the navigation of one bound editor does at an offset: the actions of the Navigate menu and the keys. */
internal interface BindingNavigation {
    fun goToDefinition(offset: Int)

    fun findUsages(offset: Int)
}

/**
 * The navigation of one window (ADR 0146), owned by its `CodeIntelligence`: the [history], the bound editor that has
 * the focus, the actions of each bound editor ([register]), and the jumps between places, which the history records.
 * FX thread.
 *
 * @param bindings the bound editors of the window.
 * @param fallbackHost the host to open files with when no bound editor is at hand (Back after its editor closed).
 * @param focusedSource the editor with a symbol source that has the focus (ADR 0201), which Back and Forward step from
 *   when no bound editor has it.
 */
internal class Navigation(
    val history: NavigationHistory,
    private val bindings: () -> List<DocumentBinding>,
    private val fallbackHost: () -> FileViewHost?,
    private val focusedSource: () -> ExtensibleCodeEditor? = { null },
) {
    /** Whether a binding's editor has the focus of its window; tests without a scene replace it. */
    var isFocused: (DocumentBinding) -> Boolean = ::hasFocus

    private val actions = LinkedHashMap<DocumentBinding, BindingNavigation>()

    /** Makes [navigation] the actions of [binding] until the handle is closed. */
    fun register(
        binding: DocumentBinding,
        navigation: BindingNavigation,
    ): AutoCloseable {
        actions[binding] = navigation
        return AutoCloseable { actions.remove(binding, navigation) }
    }

    /** The bound editor with the focus, `null` if the focus is elsewhere. */
    fun focused(): DocumentBinding? = bindings().firstOrNull { !it.isClosed && isFocused(it) }

    /** The actions of [binding], if its navigation is attached. */
    fun actionsOf(binding: DocumentBinding): BindingNavigation? = actions[binding]

    private val structures = LinkedHashMap<DocumentBinding, () -> Unit>()

    /** Makes [show] the file structure of [binding] (ADR 0149) until the handle is closed. */
    fun registerStructure(
        binding: DocumentBinding,
        show: () -> Unit,
    ): AutoCloseable {
        structures[binding] = show
        return AutoCloseable { structures.remove(binding, show) }
    }

    /** What shows the file structure of [binding], if attached. */
    fun structureOf(binding: DocumentBinding): (() -> Unit)? = structures[binding]

    /** Jumps from the caret of [from] to [to], recorded in the history. */
    fun jump(
        from: DocumentBinding,
        to: SourcePosition,
    ): Boolean {
        history.record(caretPosition(from), to)
        return go(to, from)
    }

    /**
     * Jumps to [to] from the caret of [from] (recorded in the history), or, without a bound editor to start from (a
     * missing or closed [from]), opens it through the host without a place to come back to (go to symbol from the
     * explorer, or a Find in Files match whose editor closed while the popup was open). `false` if it went nowhere: no
     * editor of the window ever had a host to open it through, or the host could not show the file.
     */
    fun open(
        from: DocumentBinding?,
        to: SourcePosition,
    ): Boolean = if (from != null && !from.isClosed) jump(from, to) else go(to, null)

    /** Goes back to the place before the last jump; `false` if there is none. */
    fun back(): Boolean = step(history::back)

    /** Goes forward again; `false` if there is nothing ahead. */
    fun forward(): Boolean = step(history::forward)

    private fun step(next: (SourcePosition?) -> SourcePosition?): Boolean {
        val focused = focused()
        if (focused != null) {
            go(next(caretPosition(focused)) ?: return false, focused)
            return true
        }
        val source = focusedSource()
        val target = next(source?.let(::caretPosition)) ?: return false
        if (source != null) goFrom(source, target) else go(target, null)
        return true
    }

    /**
     * Shows [target] from the focused editor with a symbol source: in it if it shows that file (the caret moved there),
     * else through its host.
     */
    private fun goFrom(
        source: ExtensibleCodeEditor,
        target: SourcePosition,
    ) {
        if (sameFile(source.file.value, target.file)) {
            source.jumpTo(source.offsetOf(TextPosition(target.line, target.column)))
        } else {
            source.host.openFile(target.file, target.line, target.column)
        }
    }

    /**
     * Shows [target]: in the editor of [from] if it has the focus and shows that file (the caret moved there), else
     * through the host, which selects the file's tab (or opens it) and puts the caret there. `false` without a host.
     */
    private fun go(
        target: SourcePosition,
        from: DocumentBinding?,
    ): Boolean {
        if (from != null && !from.isClosed && sameFile(from.file, target.file) && isFocused(from)) {
            from.editor.jumpTo(from.offsetOf(Position(target.line, target.column)))
            from.editor.popupOwner?.requestFocus()
            return true
        }
        val host = from?.editor?.host ?: bindings().firstOrNull()?.editor?.host ?: fallbackHost()
        return host?.openFile(target.file, target.line, target.column) ?: false
    }
}

/** Where the caret of [binding] is. */
internal fun caretPosition(binding: DocumentBinding): SourcePosition {
    val position = binding.positionOf(binding.editor.caretOffset)
    return SourcePosition(binding.file, position.line, position.character)
}

/** Where the caret of [editor] is. */
private fun caretPosition(editor: ExtensibleCodeEditor): SourcePosition {
    val position = editor.positionOf(editor.caretOffset)
    return SourcePosition(editor.file.value, position.line, position.column)
}

/** Whether [a] and [b] name the same file, compared absolute and normalized (no file system access). */
internal fun sameFile(
    a: Path,
    b: Path,
): Boolean = a.toAbsolutePath().normalize() == b.toAbsolutePath().normalize()

/** Whether the text area of [binding]'s editor is the focus owner of its scene. */
private fun hasFocus(binding: DocumentBinding): Boolean {
    val area = binding.editor.popupOwner ?: return false
    return area.scene?.focusOwner === area
}

/** Why a navigation request cannot go to a server in [state] that [supported] it or not; `null` if it can. */
internal fun navigationBlocker(
    state: ServerState,
    supported: Boolean,
): String? =
    when (state) {
        ServerState.Running -> if (supported) null else "not supported"
        ServerState.Starting, is ServerState.Restarting -> "server starting"
        ServerState.Stopped -> "server not started"
        ServerState.Unavailable -> "server not installed"
        ServerState.Untrusted -> "project not trusted"
        is ServerState.Failed -> "server stopped"
    }

/**
 * Why [method] cannot be asked of [binding]'s server now; `null` if it can. A document the server does not serve
 * (ADR 0160) cannot be asked, while the server runs for another one.
 */
internal fun navigationBlocker(
    binding: DocumentBinding,
    method: String,
): String? {
    if (!binding.served.value) return "not served by the ${binding.spec.name} language server"
    return navigationBlocker(binding.session.state.value, binding.session.features.supports(method))
}
