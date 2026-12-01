package dev.sluide.editors.intelligence.binding

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.AttachedSource
import dev.sluide.editors.intelligence.AttachedStatus
import dev.sluide.editors.intelligence.AttachedSymbols
import dev.sluide.editors.intelligence.CompletionSource
import dev.sluide.editors.intelligence.DiagnosticsSourceEntry
import dev.sluide.editors.intelligence.FormatSourceEntry
import dev.sluide.editors.intelligence.HoverSourceEntry
import dev.sluide.editors.intelligence.KeyPathSourceEntry
import dev.sluide.editors.intelligence.StatusSourceEntry
import dev.sluide.editors.intelligence.SymbolSourceEntry
import dev.sluide.languageservers.LanguageServers
import dev.sluide.textediting.TextPosition
import java.nio.file.Path

/**
 * The code intelligence of one code editor (ADR 0145), for its whole life: bound ([binding]) while a language server
 * serves its file, following renames and moves (bound, unbound, bound to another language, or the document moved
 * within its language), and the one context menu provider that shows the binding's items. While no server serves the
 * file, the completion of the [CompletionSource] that applies to it, if any (ADR 0145 amendment), the diagnostics of
 * the diagnostics source that applies to it, if any (ADR 0196), and the key paths of the key path source that applies
 * to it, if any (ADR 0197), the format actions of the format source that applies to it, if any (ADR 0198), and the
 * hover section and the status of the hover and status sources that apply to it, if any (ADR 0145 amendment), and the
 * navigation and rename of the symbol source that applies to it, if any (ADR 0201), all but the completion told of
 * renames they stay for. [closed] is told once on [close]. FX thread.
 */
internal class EditorAttachment(
    private val editor: ExtensibleCodeEditor,
    private val languageServers: LanguageServers,
    private val features: List<BindingFeature>,
    /** The window's bound editor of a file, for the bindings' [DocumentBinding.bindingOf]. */
    private val bindingOf: (Path) -> DocumentBinding?,
    /** The window's bound editors, for the bindings' [DocumentBinding.bindings]. */
    private val bindings: () -> List<DocumentBinding>,
    /** The window's completion source of a file, for an editor no server serves. */
    private val sourceFor: (Path) -> CompletionSource?,
    /** Gives [editor] the completion of a source until the handle is closed. */
    private val attachSource: (ExtensibleCodeEditor, CompletionSource) -> AutoCloseable,
    /** The window's diagnostics source of a file, for an editor no server serves. */
    diagnosticsSourceFor: (Path) -> DiagnosticsSourceEntry?,
    /** Shows a diagnostics source's findings in [editor] until the handle is closed. */
    attachDiagnosticsSource: (ExtensibleCodeEditor, DiagnosticsSourceEntry) -> AttachedSource,
    /** The window's key path source of a file, for an editor no server serves. */
    keyPathSourceFor: (Path) -> KeyPathSourceEntry?,
    /** Gives [editor] the key paths of a source until the handle is closed. */
    attachKeyPathSource: (ExtensibleCodeEditor, KeyPathSourceEntry) -> AttachedSource,
    /** The window's format source of a file, for an editor no server serves. */
    formatSourceFor: (Path) -> FormatSourceEntry?,
    /** Gives [editor] the format actions of a source until the handle is closed. */
    attachFormatSource: (ExtensibleCodeEditor, FormatSourceEntry) -> AttachedSource,
    /** The window's hover source of a file, for an editor no server serves. */
    hoverSourceFor: (Path) -> HoverSourceEntry?,
    /** Gives [editor]'s hover the section of a source until the handle is closed. */
    attachHoverSource: (ExtensibleCodeEditor, HoverSourceEntry) -> AttachedSource,
    /** The window's status source of a file, for an editor no server serves. */
    statusSourceFor: (Path) -> StatusSourceEntry?,
    /** Shows a source's status in [editor] until the handle is closed. */
    attachStatusSource: (ExtensibleCodeEditor, StatusSourceEntry) -> AttachedStatus,
    /** The window's symbol source of a file, for an editor no server serves. */
    symbolSourceFor: (Path) -> SymbolSourceEntry?,
    /** Gives [editor] the navigation and rename of a source until the handle is closed. */
    attachSymbolSource: (ExtensibleCodeEditor, SymbolSourceEntry) -> AttachedSymbols,
    private val closed: () -> Unit,
) : AutoCloseable {
    /** The binding while the editor's file is served. */
    var binding: DocumentBinding? = null
        private set

    private var isClosed = false

    /** The source whose completion the editor has, and its handle. */
    private var source: CompletionSource? = null
    private var sourceCompletion: AutoCloseable? = null

    /** The diagnostics source whose findings the editor shows. */
    private val diagnostics = FollowedSource(diagnosticsSourceFor) { attachDiagnosticsSource(editor, it) }

    /** The key path source whose paths the editor shows. */
    private val keyPaths = FollowedSource(keyPathSourceFor) { attachKeyPathSource(editor, it) }

    /** The format source whose actions the editor has. */
    private val formats = FollowedSource(formatSourceFor) { attachFormatSource(editor, it) }

    /** The hover source whose section the editor's hover shows. */
    private val hovers = FollowedSource(hoverSourceFor) { attachHoverSource(editor, it) }

    /** The status source whose item and banner the editor shows. */
    private val statuses = FollowedSource(statusSourceFor) { attachStatusSource(editor, it) }

    /** The symbol source whose navigation and rename the editor has. */
    private val symbols = FollowedSource(symbolSourceFor) { attachSymbolSource(editor, it) }

    // A provider per editor, not per binding: the editor's menu items cannot be removed, and a file renamed back and
    // forth binds again.
    init {
        editor.addContextMenuItems { target ->
            val symbolItems = symbols.attached?.menuItems(editor.offsetOf(TextPosition(target.line, target.column)))
            binding?.menuItems(target).orEmpty() + symbolItems.orEmpty() +
                diagnostics.attached?.menuItems().orEmpty() + keyPaths.attached?.menuItems().orEmpty() +
                formats.attached?.menuItems().orEmpty()
        }
    }

    private val fileSubscription = editor.file.subscribe { file -> follow(file) }

    /** Binds, unbinds or moves the document for the editor's file now at [file]. */
    private fun follow(file: Path) {
        if (isClosed) return
        val spec = languageServers.specFor(file)
        val current = binding
        if (current != null && spec == current.spec) {
            current.moved(file)
            return
        }
        current?.close()
        binding = null
        followSources(file.takeIf { spec == null })
        if (spec != null) {
            binding = DocumentBinding(editor, spec, languageServers, bindingOf, bindings).also { it.attach(features) }
        }
    }

    /**
     * The window's sources changed: the editor gets the completion, diagnostics, key paths, format actions, hover
     * section, status and symbols of those that apply now.
     */
    fun sourcesChanged() {
        if (isClosed) return
        if (binding == null) followSources(editor.file.value)
    }

    /**
     * The sources' answers for [file] may differ now ([dev.sluide.editors.intelligence.CodeIntelligence.refreshSources]):
     * if the editor shows it, its diagnostics, status and hover sources run again at once (a served or closed editor has
     * none attached).
     */
    fun refresh(file: Path) {
        val shown =
            editor.file.value
                .toAbsolutePath()
                .normalize()
        if (shown != file.toAbsolutePath().normalize()) return
        diagnostics.attached?.refresh()
        statuses.attached?.refresh()
        hovers.attached?.refresh()
    }

    /**
     * Gives the editor what the sources that apply to [file] add (none for `null`); key path crumbs attached anew go
     * before the status item, which stays at the end of the status bar.
     */
    private fun followSources(file: Path?) {
        followSource(file)
        diagnostics.follow(file)
        val crumbsAdded = keyPaths.follow(file)
        formats.follow(file)
        hovers.follow(file)
        statuses.follow(file)
        symbols.follow(file)
        if (crumbsAdded) statuses.attached?.keepLast()
    }

    /** Gives the editor the completion of the source that applies to [file] (none for `null`), if not already. */
    private fun followSource(file: Path?) {
        val wanted = file?.let(sourceFor)
        if (wanted === source) return
        sourceCompletion?.close()
        sourceCompletion = null
        source = wanted
        if (wanted != null) sourceCompletion = attachSource(editor, wanted)
    }

    /** Unbinds for good: the editor was disposed or the window closed. */
    override fun close() {
        if (isClosed) return
        isClosed = true
        fileSubscription.unsubscribe()
        sourceCompletion?.close()
        diagnostics.close()
        keyPaths.close()
        formats.close()
        hovers.close()
        statuses.close()
        symbols.close()
        binding?.close()
        binding = null
        closed()
    }
}

/**
 * The in-process source of one kind ([E], a registry entry) that an editor shows: the one [entryFor] its file names,
 * [attach]ed while it applies; the same source is told when the file is another one than before.
 */
private class FollowedSource<E : Any, A : AttachedSource>(
    private val entryFor: (Path) -> E?,
    private val attach: (E) -> A,
) : AutoCloseable {
    private var entry: E? = null

    /** The attached source's handle, while one is. */
    var attached: A? = null
        private set

    /** The file the source last ran for, to tell it of a rename it stays for. */
    private var file: Path? = null

    /** Attaches the source that applies to [file] (none for `null`), if not already; whether it attached one anew. */
    fun follow(file: Path?): Boolean {
        val wanted = file?.let(entryFor)
        val renamed = file != this.file
        this.file = file
        if (wanted === entry) {
            if (renamed) attached?.fileChanged()
            return false
        }
        attached?.close()
        attached = null
        entry = wanted
        if (wanted != null) attached = attach(wanted)
        return wanted != null
    }

    /** Detaches for good: the menu provider, still asked by a disposed editor's menu, gets no items any more. */
    override fun close() {
        attached?.close()
        attached = null
    }
}
