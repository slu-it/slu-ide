package dev.sluide.editors.intelligence

import dev.sluide.editors.core.PreviewTexts
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.intelligence.binding.BindingFeature
import dev.sluide.editors.intelligence.binding.ServedFeatures
import dev.sluide.editors.intelligence.completion.CompletionFeature
import dev.sluide.editors.intelligence.diagnostics.DiagnosticsFeature
import dev.sluide.editors.intelligence.navigation.Navigation
import dev.sluide.editors.intelligence.navigation.NavigationFeature
import dev.sluide.editors.intelligence.navigation.OccurrencesFeature
import dev.sluide.editors.intelligence.rename.RenameFeature
import dev.sluide.editors.intelligence.semantic.SemanticTokensFeature
import dev.sluide.editors.intelligence.server.RestartServerItem
import dev.sluide.editors.intelligence.server.ServerBannerFeature
import dev.sluide.editors.intelligence.signature.SignatureFeature
import dev.sluide.editors.intelligence.symbols.FileStructureFeature
import dev.sluide.editors.intelligence.ui.HoverFeature
import dev.sluide.editors.intelligence.ui.ServerHoverFeature
import dev.sluide.editors.intelligence.workspace.ConfigProblem
import dev.sluide.editors.intelligence.workspace.ConfigProblemsFeature
import dev.sluide.editors.intelligence.workspace.EnvironmentBannerFeature
import dev.sluide.editors.intelligence.workspace.WorkspaceStatusFeature
import javafx.beans.value.ObservableValue
import javafx.collections.ObservableMap
import javafx.collections.ObservableSet
import java.nio.file.Path

/**
 * The features of every binding, in order: the server banner, the project status line, the environment banner and the
 * configuration problems banner (always attached; for a document the server does not serve the server banner, the
 * status line and the config problems banner show nothing, and the environment banner shows the gate's reason),
 * then, only while the document is served ([ServedFeatures], ADR 0160): navigation, rename, file structure,
 * diagnostics and quick fixes, semantic tokens, completion, signature help, the server's hover, the hover popup, the
 * restart item last. Hover providers are asked and context menu items shown in the order their features attach.
 */
internal fun builtInFeatures(
    notNow: ObservableSet<String>,
    environmentNotNow: ObservableSet<Path>,
    configProblemsNotNow: ObservableMap<Path, List<ConfigProblem>>,
    prompts: InstallPrompts,
    navigation: Navigation,
    libraryReadOnly: () -> Boolean,
    revealInExplorer: (Path) -> Unit,
    previewTexts: PreviewTexts,
    highlighter: (Path, String) -> SyntaxHighlighter?,
    editorFont: ObservableValue<String>,
    runInTerminal: (folder: Path, name: String, command: String) -> Unit,
): List<BindingFeature> =
    listOf(
        ServerBannerFeature(notNow, prompts),
        WorkspaceStatusFeature(revealInExplorer),
        EnvironmentBannerFeature(environmentNotNow, prompts, runInTerminal),
        ConfigProblemsFeature(configProblemsNotNow),
        ServedFeatures(
            listOf(
                NavigationFeature(
                    navigation,
                    previewTexts = previewTexts,
                    highlighter = highlighter,
                    editorFont = editorFont,
                ),
                OccurrencesFeature(),
                RenameFeature(libraryReadOnly),
                FileStructureFeature(navigation),
                DiagnosticsFeature(libraryReadOnly),
                SemanticTokensFeature(),
                CompletionFeature(),
                SignatureFeature(),
                ServerHoverFeature(),
                HoverFeature(),
                RestartServerItem,
            ),
        ),
    )
