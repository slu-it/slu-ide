package dev.sluide.editors.intelligence.sourcesymbols

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.editors.core.ConstantValue
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.PreviewTexts
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.intelligence.AttachedSymbols
import dev.sluide.editors.intelligence.FIND_USAGES_KEYS
import dev.sluide.editors.intelligence.GO_TO_DEFINITION_KEYS
import dev.sluide.editors.intelligence.RENAME_KEYS
import dev.sluide.editors.intelligence.SymbolSource
import dev.sluide.editors.intelligence.binding.SourcePosition
import dev.sluide.editors.intelligence.navigation.DefinitionLink
import dev.sluide.editors.intelligence.navigation.DiskLines
import dev.sluide.editors.intelligence.navigation.LineReader
import dev.sluide.editors.intelligence.navigation.OCCURRENCE_CSS
import dev.sluide.editors.intelligence.navigation.OccurrenceModel
import dev.sluide.editors.intelligence.navigation.TargetChooser
import dev.sluide.editors.intelligence.navigation.TargetPopup
import dev.sluide.editors.intelligence.navigation.TargetView
import dev.sluide.editors.intelligence.navigation.menuItem
import dev.sluide.editors.intelligence.rename.RenamePopupView
import dev.sluide.editors.intelligence.rename.RenameView
import dev.sluide.editors.intelligence.ui.fxDelay
import javafx.application.Platform
import javafx.beans.value.ObservableValue
import javafx.scene.control.MenuItem
import java.nio.file.Path
import java.util.concurrent.Executor
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Go to definition, find usages, the occurrences at the caret and rename in editors no language server serves, from a
 * [SymbolSource] (ADR 0201), as in bound editors (ADR 0146, ADR 0149): Shortcut+B, Alt+F7 and Shift+F6 as the editor's
 * key bindings, the Shortcut+hover link and Shortcut+click, the context menu's items and, through [navigations], the
 * Navigate menu's. FX thread.
 *
 * @param executor runs each question to the source; a named virtual thread per question by default.
 * @param dispatch brings an answer back to the FX thread.
 * @param delay how long the caret rests on a word before its occurrences are asked.
 * @param schedule runs an action after a delay unless the handle is closed first.
 * @param lines reads the lines of places in other files (a source names places of its own file only).
 * @param highlighter the highlighter of a file's text, for the preview under the list of places (ADR 0184).
 * @param editorFont the editor font as CSS, for that preview.
 * @param targets makes the list of places of an editor, given the texts of the preview.
 * @param renames makes the rename field and notes of an editor.
 */
internal class SymbolSourceFeature(
    private val executor: Executor = Executor { NamedThreads.virtual("symbol-source", it) },
    private val dispatch: (Runnable) -> Unit = Platform::runLater,
    private val delay: Duration = 300.milliseconds,
    private val schedule: (Duration, () -> Unit) -> AutoCloseable = ::fxDelay,
    private val lines: LineReader = DiskLines(),
    highlighter: (Path, String) -> SyntaxHighlighter? = { _, _ -> null },
    editorFont: ObservableValue<String> = ConstantValue(""),
    private val targets: (ExtensibleCodeEditor, PreviewTexts) -> TargetView = { editor, texts ->
        TargetPopup(editor, highlighter, texts, editorFont)
    },
    private val renames: (ExtensibleCodeEditor) -> RenameView = ::RenamePopupView,
) {
    /** The symbol handles of this window's editors, for the Navigate menu. */
    internal val navigations = SymbolNavigations()

    /**
     * Gives [editor] the symbols of [source] until the handle is closed; a jump is [record]ed in the window's
     * Back/Forward history, and the preview under the list of places shows the window's [previewTexts].
     */
    fun attach(
        editor: ExtensibleCodeEditor,
        source: SymbolSource,
        record: (from: SourcePosition, to: SourcePosition) -> Unit,
        previewTexts: PreviewTexts,
    ): AttachedSymbols {
        val symbols = SymbolEditor(editor, source, executor, dispatch, record)
        val view = targets(editor, previewTexts)
        val chooser = TargetChooser(editor, { editor.file.value }, symbols::jump, view, lines)
        val navigation = SourceNavigation(editor, symbols, chooser)
        val rename = SourceRename(editor, symbols, renames(editor))
        lateinit var link: DefinitionLink
        val links = SymbolLinks(symbols) { link.refresh() }
        link = DefinitionLink(editor, { true }, links::linkAt, navigation::goToDefinition)
        val occurrences = OccurrenceModel(SourceOccurrenceHost(editor, symbols), delay, schedule)
        val handles =
            listOf(
                symbols,
                chooser,
                navigation,
                rename,
                links,
                link,
                navigations.register(editor, navigation),
                editor.addStylesheet(OCCURRENCE_CSS),
                editor.caretOffsetProperty
                    .subscribe { _, offset -> occurrences.caretMoved(offset.toInt()) }
                    .let { subscription -> AutoCloseable { subscription.unsubscribe() } },
                // The places listed are of the text before the edit.
                editor.onTextChange {
                    chooser.hide()
                    occurrences.textChanged(editor.caretOffset)
                },
                AutoCloseable { occurrences.close() },
                editor.addKeyBinding(GO_TO_DEFINITION_KEYS) {
                    navigation.goToDefinition(editor.caretOffset)
                    true
                },
                editor.addKeyBinding(FIND_USAGES_KEYS) {
                    navigation.findUsages(editor.caretOffset)
                    true
                },
                editor.addKeyBinding(RENAME_KEYS) {
                    rename.start(editor.caretOffset)
                    true
                },
            )
        return object : AttachedSymbols {
            override fun fileChanged() = symbols.fileChanged()

            // The items act at the right-click's place: the editor asks for them with it.
            override fun menuItems() = emptyList<MenuItem>()

            override fun menuItems(offset: Int) =
                listOf(
                    menuItem("Go to Definition", GO_TO_DEFINITION_KEYS, null) { navigation.goToDefinition(offset) },
                    menuItem("Find Usages", FIND_USAGES_KEYS, null) { navigation.findUsages(offset) },
                    menuItem("Rename…", RENAME_KEYS, "read-only".takeUnless { editor.canApplyEdits }) {
                        rename.start(offset)
                    },
                )

            override fun close() = handles.asReversed().forEach { it.close() }
        }
    }
}
