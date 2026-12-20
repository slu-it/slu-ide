package dev.sluide.editors.intelligence

import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.ConstantValue
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.PreviewTexts
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.intelligence.binding.AddedFeatures
import dev.sluide.editors.intelligence.binding.BindingFeature
import dev.sluide.editors.intelligence.binding.DocumentBinding
import dev.sluide.editors.intelligence.binding.EditorAttachment
import dev.sluide.editors.intelligence.binding.SourcePosition
import dev.sluide.editors.intelligence.completion.CompletionFeature
import dev.sluide.editors.intelligence.diagnostics.ProblemNavigations
import dev.sluide.editors.intelligence.diagnostics.SourceDiagnosticsFeature
import dev.sluide.editors.intelligence.format.FormatFeature
import dev.sluide.editors.intelligence.format.FormatNavigations
import dev.sluide.editors.intelligence.keypath.KeyPathFeature
import dev.sluide.editors.intelligence.keypath.KeyPathNavigations
import dev.sluide.editors.intelligence.navigation.BindingNavigation
import dev.sluide.editors.intelligence.navigation.BoundText
import dev.sluide.editors.intelligence.navigation.DEFINITION
import dev.sluide.editors.intelligence.navigation.DiskLines
import dev.sluide.editors.intelligence.navigation.Navigation
import dev.sluide.editors.intelligence.navigation.REFERENCES
import dev.sluide.editors.intelligence.navigation.TargetPreviewTexts
import dev.sluide.editors.intelligence.navigation.navigationBlocker
import dev.sluide.editors.intelligence.server.hasStarted
import dev.sluide.editors.intelligence.sourcesymbols.SymbolSourceFeature
import dev.sluide.editors.intelligence.status.StatusFeature
import dev.sluide.editors.intelligence.symbols.DOCUMENT_SYMBOL
import dev.sluide.editors.intelligence.symbols.GoToSymbol
import dev.sluide.editors.intelligence.symbols.WorkspaceSymbolRow
import dev.sluide.editors.intelligence.symbols.workspaceSymbolCell
import dev.sluide.editors.intelligence.ui.SearchAnchor
import dev.sluide.editors.intelligence.ui.SearchPopup
import dev.sluide.editors.intelligence.ui.SourceHoverFeature
import dev.sluide.editors.intelligence.workspace.ConfigProblem
import dev.sluide.languageservers.LanguageServerSpec
import dev.sluide.languageservers.LanguageServers
import dev.sluide.languageservers.ServerAvailability
import javafx.application.Platform
import javafx.beans.value.ObservableValue
import javafx.collections.FXCollections
import javafx.collections.ObservableMap
import javafx.collections.ObservableSet
import javafx.stage.Window
import java.io.IOException
import java.nio.file.Path

/**
 * The editor's code intelligence of one window (ADR 0145), a [CodeEditorExtension]: binds every code editor whose file
 * a language server serves ([LanguageServers.specFor]) to that server, and binds again when the file is renamed (to or
 * from `.py`, out of the project). Each binding gets the [features], in order. When an installer's command changes
 * (install, update, rollback, custom path) the servers that were started restart; when one becomes ready, the servers
 * of bound editors start. FX thread; [close] with the window.
 */
class CodeIntelligence internal constructor(
    private val languageServers: LanguageServers,
    /** The window's Not Now answers of the install banner, by spec id; until the app restarts. */
    internal val notNow: ObservableSet<String>,
    /** The completion of the editors a [CompletionSource] serves. */
    private val sourceCompletion: CompletionFeature = CompletionFeature(),
    /** The diagnostics of the editors a [DiagnosticsSource] serves. */
    private val sourceDiagnostics: SourceDiagnosticsFeature = SourceDiagnosticsFeature(),
    /** The key paths of the editors a [KeyPathSource] serves. */
    private val keyPaths: KeyPathFeature = KeyPathFeature(),
    /** Reformat, Minify and Sort Keys in the editors a [FormatSource] serves. */
    private val formats: FormatFeature = FormatFeature(),
    /** The hover section of the editors a [HoverSource] serves. */
    private val hovers: SourceHoverFeature = SourceHoverFeature(),
    /** The status item and banner of the editors a [StatusSource] serves. */
    private val statuses: StatusFeature = StatusFeature(),
    /** Navigation and rename in the editors a [SymbolSource] serves. */
    private val sourceSymbols: SymbolSourceFeature = SymbolSourceFeature(),
    featuresOf: CodeIntelligence.(ObservableSet<String>) -> List<BindingFeature>,
) : CodeEditorExtension,
    AutoCloseable {
    /**
     * @param languageServers the window's servers.
     * @param prompts the user's Don't Ask Again answers of the install banner.
     * @param libraryReadOnly whether workspace edits refuse closed library files (ADR 0150); any thread.
     * @param highlighter the highlighter of a file's text, for the preview under the lists of places (ADR 0184).
     * @param editorFont the editor font as CSS, for that preview.
     */
    constructor(
        languageServers: LanguageServers,
        prompts: InstallPrompts,
        highlighter: (Path, String) -> SyntaxHighlighter? = { _, _ -> null },
        editorFont: ObservableValue<String> = ConstantValue(""),
        libraryReadOnly: () -> Boolean,
    ) : this(
        languageServers,
        FXCollections.observableSet(),
        CompletionFeature(),
        SourceDiagnosticsFeature(),
        KeyPathFeature(),
        FormatFeature(),
        SourceHoverFeature(),
        StatusFeature(),
        SymbolSourceFeature(highlighter = highlighter, editorFont = editorFont),
        { notNow ->
            builtInFeatures(
                notNow,
                environmentNotNow,
                configProblemsNotNow,
                prompts,
                navigation,
                libraryReadOnly,
                { revealInExplorer(it) },
                previewTexts,
                highlighter,
                editorFont,
            ) { folder, name, command -> runInTerminal(folder, name, command) }
        },
    )

    /** Selects a folder in the window's explorer, for a click on the project status line (ADR 0151); set by the app. */
    var revealInExplorer: (Path) -> Unit = {}

    /**
     * Opens a terminal tab named `name` in `folder` and runs `command` there, for the environment banner's button
     * (ADR 0151); FX thread, set by the app.
     */
    var runInTerminal: (folder: Path, name: String, command: String) -> Unit = { _, _, _ -> }

    /** The project folders whose environment banner the user put off with Not Now in this window; until restart. */
    internal val environmentNotNow: ObservableSet<Path> = FXCollections.observableSet()

    /** The problems of each config file whose banner the user put off with Not Now in this window; until restart. */
    internal val configProblemsNotNow: ObservableMap<Path, List<ConfigProblem>> = FXCollections.observableHashMap()

    private val attachments = LinkedHashSet<EditorAttachment>()

    /** F2 and Shift+F2 of every editor extended, bound or not, and the one that has the focus. */
    internal val problems = ProblemNavigations()

    /** A registered completion source; told apart by identity, so one source may be added twice. */
    private class SourceEntry(
        val appliesTo: (Path) -> Boolean,
        val source: CompletionSource,
    )

    private val sources = mutableListOf<SourceEntry>()

    /** The host of the editor extended last, to open files when no bound editor is left (ADR 0146). */
    private var lastHost: FileViewHost? = null

    /** Back and Forward of the window: the places navigation jumps left (ADR 0146). */
    val history = NavigationHistory()

    internal val navigation =
        Navigation(history, { attachments.mapNotNull { it.binding } }, { lastHost }) {
            sourceSymbols.navigations.focused()
        }

    /** The texts of the preview under the lists of places: [unsavedTexts], else the disk off the FX thread. */
    internal val previewTexts: PreviewTexts = TargetPreviewTexts(::unsavedTexts, DiskLines.READER, Platform::runLater)

    /** The editors whose text the preview reads instead of the disk: the bound ones and those with a symbol source. */
    internal fun unsavedTexts(): List<BoundText> =
        bindings().map { binding -> BoundText(binding.file) { binding.editor.text } } +
            sourceSymbols.navigations.editors.map { editor -> BoundText(editor.file.value) { editor.text } }

    /** The features other modules added ([addBindingFeature]), one feature after the built-in ones. */
    private val added = AddedFeatures()
    private val features = featuresOf(notNow) + added
    private val subscriptions = mutableListOf<AutoCloseable>()
    private var closed = false

    init {
        for (spec in languageServers.specs) {
            val installer = spec.installer ?: continue
            subscriptions += installer.onCommandChanged { restartIfStarted(spec) }
            val ready =
                installer.availability.subscribe { old, now ->
                    if (now == ServerAvailability.Ready && old != ServerAvailability.Ready) startBound(spec)
                }
            subscriptions += AutoCloseable { ready.unsubscribe() }
        }
    }

    /** Binds [editor] while a server serves its file; nothing once the window closed this ([close]). */
    override fun extend(editor: ExtensibleCodeEditor): AutoCloseable? {
        if (closed) return null
        lastHost = editor.host
        lateinit var attachment: EditorAttachment
        lateinit var keys: AutoCloseable
        attachment =
            EditorAttachment(
                editor,
                languageServers,
                features,
                ::bindingFor,
                ::bindings,
                ::sourceFor,
                sourceCompletion::attachSource,
                diagnosticsSources::sourceFor,
                { target, entry -> sourceDiagnostics.attach(target, entry.name, entry.source) },
                keyPathSources::sourceFor,
                { target, entry -> keyPaths.attach(target, entry.name, entry.source, history::record) },
                formatSources::sourceFor,
                { target, entry -> formats.attach(target, entry.source) },
                hoverSources::sourceFor,
                { target, entry -> hovers.attach(target, entry.source) },
                statusSources::sourceFor,
                { target, entry -> statuses.attach(target, entry.source) },
                symbolSources::sourceFor,
                { target, entry -> sourceSymbols.attach(target, entry.source, history::record, previewTexts) },
            ) {
                attachments -= attachment
                keys.close()
            }
        keys = problems.attach(editor)
        attachments += attachment
        return attachment
    }

    /**
     * Gives editors whose file [appliesTo] (and that no language server serves) completion from [source], until the
     * handle is closed (ADR 0145 amendment); FX thread.
     */
    fun addCompletionSource(
        appliesTo: (Path) -> Boolean,
        source: CompletionSource,
    ): AutoCloseable {
        val entry = SourceEntry(appliesTo, source)
        sources += entry
        attachments.toList().forEach { it.sourcesChanged() }
        return AutoCloseable {
            sources -= entry
            attachments.toList().forEach { it.sourcesChanged() }
        }
    }

    private val diagnosticsSources = DiagnosticsSources { attachments.toList().forEach { it.sourcesChanged() } }

    /**
     * Gives editors whose file [appliesTo] (and that no language server serves) the diagnostics of [source], named
     * [name] in the hover (`JSON`), until the handle is closed (ADR 0196); the first registered that applies wins. FX
     * thread.
     */
    fun addDiagnosticsSource(
        appliesTo: (Path) -> Boolean,
        name: String,
        source: DiagnosticsSource,
    ): AutoCloseable = diagnosticsSources.add(appliesTo, name, source)

    private val keyPathSources = KeyPathSources { attachments.toList().forEach { it.sourcesChanged() } }

    /**
     * Gives editors whose file [appliesTo] (and that no language server serves) the key paths of [source], named
     * [name] in the menus (`JSON`, `YAML`), until the handle is closed (ADR 0197): the path at the caret in the status
     * bar. The first registered that applies wins. FX thread.
     */
    fun addKeyPathSource(
        appliesTo: (Path) -> Boolean,
        name: String,
        source: KeyPathSource,
    ): AutoCloseable = keyPathSources.add(appliesTo, name, source)

    /** The Navigate menu's Go to Path: the editors with key paths and the focused one. */
    internal val keyPathNavigations: KeyPathNavigations get() = keyPaths.navigations

    /** Opens the Go to field of the focused editor with a key path source (ADR 0197); `false` without one. */
    fun goToKeyPath(): Boolean = keyPathNavigations.goTo()

    /** Why Go to Path cannot act now ("no editor with key paths focused"), `null` if it can; for the Navigate menu. */
    fun goToKeyPathBlocker(): String? = keyPathNavigations.blocker()

    private val formatSources = FormatSources { attachments.toList().forEach { it.sourcesChanged() } }

    /**
     * Gives editors whose file [appliesTo] (and that no language server serves) the actions of [source] (ADR 0198):
     * context menu items and Shortcut+Alt+L for Reformat, until the handle is closed. The first registered that
     * applies wins. FX thread.
     */
    fun addFormatSource(
        appliesTo: (Path) -> Boolean,
        source: FormatSource,
    ): AutoCloseable = formatSources.add(appliesTo, source)

    /** The Code menu's items: the editors with a format source and the focused one. */
    internal val formatNavigations: FormatNavigations get() = formats.navigations

    /** Runs [action] in the focused editor of this window (ADR 0198); `false` without one whose source offers it. */
    fun format(action: FormatAction): Boolean = formatNavigations.format(action)

    /** Why [action] cannot run now ("The file is read-only"), `null` if it can; for the Code menu. */
    fun formatBlocker(action: FormatAction): String? = formatNavigations.blocker(action)

    /** The label of [action] for the focused editor ("Reformat Selection" with a selection), else the "File" form. */
    fun formatLabel(action: FormatAction): String = formatNavigations.label(action)

    private val hoverSources = HoverSources { attachments.toList().forEach { it.sourcesChanged() } }

    /**
     * Gives editors whose file [appliesTo] (and that no language server serves) a hover section from [source], after
     * the diagnostics' section, until the handle is closed (ADR 0145 amendment). The first registered that applies
     * wins. FX thread.
     */
    fun addHoverSource(
        appliesTo: (Path) -> Boolean,
        source: HoverSource,
    ): AutoCloseable = hoverSources.add(appliesTo, source)

    private val statusSources = StatusSources { attachments.toList().forEach { it.sourcesChanged() } }

    /** The symbol sources ([addSymbolSource], ADR 0201). */
    internal val symbolSources = SymbolSources { attachments.toList().forEach { it.sourcesChanged() } }

    /**
     * Gives editors whose file [appliesTo] (and that no language server serves) the status of [source] (ADR 0145
     * amendment): a label in the status line before its metrics (ADR 0213) with a menu of its actions, and a banner,
     * until the handle is closed. The first registered that applies wins. FX thread.
     */
    fun addStatusSource(
        appliesTo: (Path) -> Boolean,
        source: StatusSource,
    ): AutoCloseable = statusSources.add(appliesTo, source)

    /**
     * Runs the diagnostics, status and hover sources of every editor of [file] again at once, without the delay after a
     * change: their answers may differ for the same text now (another schema chosen, a download done). A hover showing
     * asks again. FX thread.
     */
    fun refreshSources(file: Path) = attachments.toList().forEach { it.refresh(file) }

    /**
     * Gives the bindings of [specId]'s server ([LanguageServerSpec.id]) [feature] as well, those bound now and later,
     * after the built-in features (ADR 0145 amendment): for a feature of another module, such as rust-tests' runnables
     * of rust-analyzer. It attaches for the binding's whole life, served or not; closing the handle detaches it from
     * every binding. FX thread.
     */
    fun addBindingFeature(
        specId: String,
        feature: BindingFeature,
    ): AutoCloseable = added.add(specId, feature)

    /** The source of the editors of [file], the first registered that applies to it. */
    private fun sourceFor(file: Path): CompletionSource? = sources.firstOrNull { it.appliesTo(file) }?.source

    /** The bound editor that has the focus, `null` if the focus is elsewhere. */
    val focusedBinding: DocumentBinding? get() = navigation.focused()

    /** Why Go to Definition cannot act now ("server starting"…), `null` if it can; for the Navigate menu. */
    fun definitionBlocker(): String? = focusedBlocker(DEFINITION)

    /** Why Find Usages cannot act now, `null` if it can; for the Navigate menu. */
    fun usagesBlocker(): String? = focusedBlocker(REFERENCES)

    /**
     * Go to Definition at the caret of the focused bound editor, else of the focused one with a symbol source (ADR
     * 0201); `false` without one.
     */
    fun goToDefinition(): Boolean =
        atCaret { actions, offset -> actions.goToDefinition(offset) } || sourceSymbols.navigations.goToDefinition()

    /** Find Usages at the caret of the focused bound editor, else of the focused one with a symbol source. */
    fun findUsages(): Boolean =
        atCaret { actions, offset -> actions.findUsages(offset) } || sourceSymbols.navigations.findUsages()

    /** Next Problem in the focused code editor, bound or not (ADR 0196); `false` without one that shows diagnostics. */
    fun nextProblem(): Boolean = problems.next()

    /** Previous Problem in the focused code editor; `false` without one that shows diagnostics. */
    fun previousProblem(): Boolean = problems.previous()

    /** The extended code editor that has the focus, bound or not, whatever it shows; `null` if the focus is elsewhere. */
    fun focusedEditor(): ExtensibleCodeEditor? = problems.focusedEditor()

    /** Why Next and Previous Problem cannot act now, `null` if they can; for the Navigate menu. */
    fun problemBlocker(): String? = problems.blocker()

    /** Why File Structure cannot act now, `null` if it can; for the Navigate menu. */
    fun fileStructureBlocker(): String? = blocker(DOCUMENT_SYMBOL)

    /** The file structure of the focused bound editor (ADR 0149); `false` without one. */
    fun fileStructure(): Boolean {
        val binding = focusedBinding ?: return false
        val show = navigation.structureOf(binding) ?: return false
        show()
        return true
    }

    /** The window Go to Symbol shows in, set by [goToSymbol]. */
    private var symbolWindow: Window? = null

    private val symbolsMade =
        lazy {
            val popup =
                SearchPopup<WorkspaceSymbolRow>(
                    { symbolAnchor() },
                    { workspaceSymbolCell(it, lastHost?.projectFolder) },
                )
            GoToSymbol(navigation, { attachments.mapNotNull { it.binding } }, popup)
        }

    /** Go to Symbol of the window (ADR 0149), made on first use. */
    internal val symbols: GoToSymbol by symbolsMade

    /** Why Go to Symbol cannot search now ("no language server running"), `null` if it can; for the Navigate menu. */
    fun goToSymbolBlocker(): String? = symbols.blocker()

    /**
     * Go to Symbol in [window]: the search popup at the top centre of its content, or a note there saying why it
     * cannot search; `false` then.
     */
    fun goToSymbol(window: Window): Boolean {
        symbolWindow = window
        return symbols.open()
    }

    /** The search popup's place for Go to Symbol: the top centre of the window's content; its focus owner gets it back. */
    private fun symbolAnchor(): SearchAnchor? {
        val scene = symbolWindow?.scene ?: return null
        val root = scene.root ?: return null
        val bounds = root.localToScreen(root.boundsInLocal) ?: return null
        return SearchAnchor(scene.window, bounds, scene.focusOwner)
    }

    /** Goes back to where the last navigation jump started ([history]); `false` if there is no such place. */
    fun back(): Boolean = navigation.back()

    /** Goes forward again after [back]; `false` if there is nothing ahead. */
    fun forward(): Boolean = navigation.forward()

    /**
     * Captures where a jump of a window-wide popup (Find in Files, ADR 0177) starts: the focused bound editor. Call
     * it when the popup opens, before it takes the focus; [jump] uses it later.
     */
    fun jumpStart(): JumpStart = JumpStart(navigation.focused())

    /**
     * Opens [file] at the 0-based [line] and [column] (UTF-16 units) like Go to Symbol does. A [start] that holds an
     * editor still open records the jump in [history], so Back returns to that editor's caret as of this call; without
     * one the file just opens through the host and nothing is recorded. `false` if it could not open the file: no editor
     * of the window ever had a host to open it through, or the host could not open it (the caller may try itself).
     */
    fun jump(
        start: JumpStart,
        file: Path,
        line: Int,
        column: Int,
    ): Boolean = navigation.open(start.from, SourcePosition(file, line, column))

    /** Why [method] cannot be asked of the focused bound editor, else of the focused one with a symbol source. */
    private fun focusedBlocker(method: String): String? {
        val binding = focusedBinding ?: return sourceSymbols.navigations.blocker()
        return navigationBlocker(binding, method)
    }

    private fun blocker(method: String): String? {
        val binding = focusedBinding ?: return "no code editor focused"
        return navigationBlocker(binding, method)
    }

    private fun atCaret(action: (BindingNavigation, Int) -> Unit): Boolean {
        val binding = focusedBinding ?: return false
        val actions = navigation.actionsOf(binding) ?: return false
        action(actions, binding.editor.caretOffset)
        return true
    }

    /**
     * The binding of the editor of [file] in this window, if one is bound (workspace edits apply to it): by path, else
     * by real path (a server may name a file through a link, e.g. `/private/var` for `/var` on macOS).
     */
    internal fun bindingFor(file: Path): DocumentBinding? {
        val wanted = file.toAbsolutePath().normalize()
        val bindings = attachments.mapNotNull { it.binding }
        bindings.firstOrNull { it.file.toAbsolutePath().normalize() == wanted }?.let { return it }
        val real = realPath(wanted) ?: return null
        return bindings.firstOrNull { realPath(it.file) == real }
    }

    /** The bound editors of the window. */
    private fun bindings(): List<DocumentBinding> = attachments.mapNotNull { it.binding }

    /** The editors extended and not disposed yet; for tests. */
    internal val attached: Set<EditorAttachment> get() = attachments

    /** Stops following the installers and unbinds every editor. */
    override fun close() {
        closed = true
        if (symbolsMade.isInitialized()) symbols.close()
        subscriptions.forEach { it.close() }
        subscriptions.clear()
        attachments.toList().forEach { it.close() }
    }

    /** The command of [spec] changed: a server that was started restarts with the new one. */
    private fun restartIfStarted(spec: LanguageServerSpec) {
        if (hasStarted(languageServers.state(spec).value)) languageServers.restart(spec)
    }

    /** [spec]'s server became available: it starts if an editor is bound to it. */
    private fun startBound(spec: LanguageServerSpec) {
        if (attachments.any { it.binding?.spec == spec }) languageServers.session(spec).ensureStarted()
    }
}

/** The real path of [file], `null` if it does not exist or cannot be resolved. */
private fun realPath(file: Path): Path? =
    try {
        file.toRealPath()
    } catch (_: IOException) {
        null
    }
