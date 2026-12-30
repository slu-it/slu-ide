package dev.sluide.ide

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.barcodes.BarcodeOptionsStore
import dev.sluide.barcodes.Barcodes
import dev.sluide.cargo.session.CargoSession
import dev.sluide.cargo.versions.CrateHintsContribution
import dev.sluide.cargo.versions.CrateVersionChecks
import dev.sluide.cargo.view.CargoFileViewer
import dev.sluide.cargo.view.CargoViews
import dev.sluide.codecs.Codecs
import dev.sluide.codereview.Reviews
import dev.sluide.coloring.Coloring
import dev.sluide.coloring.SavedColors
import dev.sluide.commandruns.ArgumentHistories
import dev.sluide.commandruns.CommandRunSession
import dev.sluide.converting.Converting
import dev.sluide.converting.FormatFamily
import dev.sluide.databases.Databases
import dev.sluide.databases.connect.ConnectionStore
import dev.sluide.databases.connect.PasswordCache
import dev.sluide.databases.settings.DatabasesSettings
import dev.sluide.databases.settings.DatabasesSettingsPage
import dev.sluide.databases.sql.QueryHistory
import dev.sluide.diagnostics.Diagnostics
import dev.sluide.docker.Docker
import dev.sluide.docker.DockerSession
import dev.sluide.docker.compose.ComposeFileViewer
import dev.sluide.docker.dockerfile.DockerBuildStore
import dev.sluide.docker.dockerfile.DockerfileBuildViewer
import dev.sluide.docker.settings.DockerSettings
import dev.sluide.docker.settings.DockerSettingsPage
import dev.sluide.dockersandbox.DockerSandbox
import dev.sluide.ebooks.EpubFileViewer
import dev.sluide.editors.area.EditorArea
import dev.sluide.editors.asciidoc.AsciidocEditingContribution
import dev.sluide.editors.asciidoc.AsciidocFileViewer
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.DefaultTextFileViewer
import dev.sluide.editors.core.FileViewer
import dev.sluide.editors.core.FileViewers
import dev.sluide.editors.core.SoftWrap
import dev.sluide.editors.core.StatusLineChoices
import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.library.LibraryCodeExtension
import dev.sluide.editors.core.settings.EditorSettingsPage
import dev.sluide.editors.intelligence.InstallPrompts
import dev.sluide.editors.java.JdtlsLogContribution
import dev.sluide.editors.java.JdtlsLogExtension
import dev.sluide.editors.java.JdtlsSpec
import dev.sluide.editors.java.JdtlsUpdates
import dev.sluide.editors.java.OutputIgnoreChecks
import dev.sluide.editors.java.settings.JavaProjectSettingsPage
import dev.sluide.editors.java.settings.JavaSettingsPage
import dev.sluide.editors.java.trust.MavenTrustCheck
import dev.sluide.editors.jsonyaml.JsonYamlContribution
import dev.sluide.editors.jsonyaml.json.JsonFileViewer
import dev.sluide.editors.jsonyaml.schema.JsonSchemas
import dev.sluide.editors.jsonyaml.yaml.YamlFileViewer
import dev.sluide.editors.markdown.MarkdownEditingContribution
import dev.sluide.editors.markdown.MarkdownFileViewer
import dev.sluide.editors.mermaid.MermaidFenceRenderer
import dev.sluide.editors.notebook.NotebookFileViewer
import dev.sluide.editors.notebook.testPage
import dev.sluide.editors.plantuml.preview.PlantUmlFenceRenderer
import dev.sluide.editors.preview.FenceRenderer
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.LivePreview
import dev.sluide.editors.preview.MarkdownRendering
import dev.sluide.editors.python.PythonFileViewer
import dev.sluide.editors.python.TySpec
import dev.sluide.editors.python.TyUpdates
import dev.sluide.editors.python.settings.PythonSettingsPage
import dev.sluide.editors.rust.RustAnalyzerSpec
import dev.sluide.editors.rust.RustAnalyzerUpdates
import dev.sluide.editors.rust.settings.RustSettingsPage
import dev.sluide.editors.simple.languages.IgnoreFileViewer
import dev.sluide.editors.toml.TomlFileViewer
import dev.sluide.editors.typescript.TypeScriptSpec
import dev.sluide.editors.typescript.TypeScriptUpdates
import dev.sluide.editors.typescript.settings.TypeScriptSettingsPage
import dev.sluide.encryptedfiles.EncryptedFiles
import dev.sluide.encryptedfiles.settings.EncryptedFilesSettings
import dev.sluide.encryptedfiles.settings.EncryptedFilesSettingsPage
import dev.sluide.encryptedfiles.ui.EncryptedFileViewer
import dev.sluide.fileexplorer.ExplorerClipboard
import dev.sluide.fileexplorer.ExplorerSettings
import dev.sluide.fileexplorer.FileExplorerView
import dev.sluide.filewatcher.FileWatcher
import dev.sluide.games.Game
import dev.sluide.games.blockbreaker.BlockBreaker
import dev.sluide.games.blockbreaker.BlockBreakerPreferences
import dev.sluide.games.common.GameZoomPreferences
import dev.sluide.games.doubles.Doubles
import dev.sluide.games.doubles.DoublesPreferences
import dev.sluide.games.minesweeper.Minesweeper
import dev.sluide.games.minesweeper.MinesweeperPreferences
import dev.sluide.games.minigolf.MiniGolf
import dev.sluide.games.minigolf.MiniGolfPreferences
import dev.sluide.games.orbitguard.OrbitGuard
import dev.sluide.games.orbitguard.OrbitGuardPreferences
import dev.sluide.games.pipepuzzle.PipePuzzle
import dev.sluide.games.pipepuzzle.PipePuzzlePreferences
import dev.sluide.games.solitaire.Solitaire
import dev.sluide.games.solitaire.SolitairePreferences
import dev.sluide.games.sudoku.Sudoku
import dev.sluide.games.sudoku.SudokuPreferences
import dev.sluide.games.wordguess.WordGuess
import dev.sluide.games.wordguess.WordGuessPreferences
import dev.sluide.git.GitBranches
import dev.sluide.git.GitCommits
import dev.sluide.git.GitFileComparison
import dev.sluide.git.GitLog
import dev.sluide.git.GitMerges
import dev.sluide.git.GitPulls
import dev.sluide.git.GitPush
import dev.sluide.git.GitRebases
import dev.sluide.git.GitRemotes
import dev.sluide.git.GitReviews
import dev.sluide.git.GitRewords
import dev.sluide.git.GitStatusService
import dev.sluide.git.GitTrustCheck
import dev.sluide.git.RemoteSourceCache
import dev.sluide.git.cli.GitCli
import dev.sluide.gitlog.GitLogView
import dev.sluide.gradle.GradleSession
import dev.sluide.gradle.trust.GradleTrustCheck
import dev.sluide.gradle.view.GradleGroovyFileViewer
import dev.sluide.gradle.view.GradleKotlinFileViewer
import dev.sluide.httpclient.HttpClientSession
import dev.sluide.httpclient.HttpEnvironmentFileViewer
import dev.sluide.httpclient.HttpFileViewer
import dev.sluide.httpclient.completion.HttpCompletionContribution
import dev.sluide.httpclient.send.SavedPassphrases
import dev.sluide.ide.clipboard.ClipboardTextTypes
import dev.sluide.ide.codeintelligence.CodeIntelligenceWiring
import dev.sluide.ide.find.FindInFilesWiring
import dev.sluide.ide.git.GitReviewSource
import dev.sluide.ide.jshell.JShellWiring
import dev.sluide.javacommon.JavaProjectSettings
import dev.sluide.jshell.completion.JShellCompletionContribution
import dev.sluide.librarycode.LibraryCodeSettings
import dev.sluide.mcp.McpProjectSettingsPage
import dev.sluide.mcp.ThoreauMcp
import dev.sluide.media.MediaFileViewer
import dev.sluide.media.MediaPreferences
import dev.sluide.media.PlaybackCoordinator
import dev.sluide.osnotifications.OsNotifications
import dev.sluide.pdf.PdfFileViewer
import dev.sluide.projectdata.ProjectDataStore
import dev.sluide.projects.LegacyRecentProjects
import dev.sluide.projects.ProjectPicker
import dev.sluide.projects.RecentProjects
import dev.sluide.projecttrust.LegacyTrustDecisions
import dev.sluide.projecttrust.ProjectTrust
import dev.sluide.projecttrust.TrustedProjects
import dev.sluide.pythontests.PythonTestLauncher
import dev.sluide.pythontests.PythonTests
import dev.sluide.pythontests.PythonTestsContribution
import dev.sluide.resourcemonitor.ResourceMonitor
import dev.sluide.rustcommon.CargoSettings
import dev.sluide.rustcommon.CargoToolchains
import dev.sluide.rustcommon.CargoTrustCheck
import dev.sluide.rusttests.RustTestLauncher
import dev.sluide.rusttests.RustTests
import dev.sluide.rusttests.RustTestsContribution
import dev.sluide.scratches.ScratchFiles
import dev.sluide.secrets.Secrets
import dev.sluide.secrets.settings.SecretsSettingsPage
import dev.sluide.settings.FontSettings
import dev.sluide.settings.ProjectSettings
import dev.sluide.settings.ProjectSettingsOpeners
import dev.sluide.settings.SettingsPages
import dev.sluide.settings.SettingsStore
import dev.sluide.settings.ThemeSettings
import dev.sluide.settings.ThemedWindows
import dev.sluide.settings.pages.AppearancePage
import dev.sluide.settings.pages.FontsPage
import dev.sluide.shellscripts.ShellScriptFileViewer
import dev.sluide.speech.ReadAloud
import dev.sluide.speech.SpeechPreferences
import dev.sluide.speech.engine.SpeechEngines
import dev.sluide.speech.install.ModelInstaller
import dev.sluide.speech.install.ModelStore
import dev.sluide.speech.kokoro.KokoroEngine
import dev.sluide.speech.settings.SpeechSettingsPage
import dev.sluide.terminal.Terminals
import dev.sluide.terminal.settings.TerminalScrollPage
import dev.sluide.terminal.settings.TerminalScrollSettings
import dev.sluide.testruns.TestRuns
import dev.sluide.texttypes.TextTypes
import dev.sluide.todos.TodoPanel
import dev.sluide.todos.Todos
import dev.sluide.translation.DownloadSizes
import dev.sluide.translation.Translate
import dev.sluide.translation.TranslationPreferences
import dev.sluide.translation.engine.LanguageDetector
import dev.sluide.translation.engine.TranslationEngine
import dev.sluide.translation.opusmt.OpusMtEngine
import dev.sluide.translation.settings.TranslationSettingsPage
import org.jsoup.Jsoup
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.config.DependencyDescriptor
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.core.MethodParameter
import java.nio.file.Path
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Verifies component scanning across modules. Beans stay lazy because JavaFX controls cannot be
 * instantiated without a running toolkit (and thus a display).
 */
class SpringWiringTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `context registers the main window and beans from all modules`() {
        SpringApplicationBuilder(SluIdeConfiguration::class.java)
            .web(WebApplicationType.NONE)
            .lazyInitialization(true)
            .run()
            .use { context ->
                val types =
                    listOf(
                        MainWindow::class.java,
                        ProjectService::class.java,
                        FileExplorerView::class.java,
                        ExplorerClipboard::class.java,
                        ExplorerSettings::class.java,
                        EditorArea::class.java,
                        FileViewers::class.java,
                        DefaultTextFileViewer::class.java,
                        SyntaxHighlighters::class.java,
                        PythonFileViewer::class.java,
                        MarkdownFileViewer::class.java,
                        AsciidocFileViewer::class.java,
                        FenceRenderers::class.java,
                        // The notebook viewer takes it as an optional parameter; see the page check below.
                        MarkdownRendering::class.java,
                        FileWatcher::class.java,
                        JsonSchemas::class.java,
                        Terminals::class.java,
                        FontSettings::class.java,
                        SettingsStore::class.java,
                        SettingsPages::class.java,
                        FontsPage::class.java,
                        ThemeSettings::class.java,
                        ThemedWindows::class.java,
                        AppearancePage::class.java,
                        TerminalScrollSettings::class.java,
                        TerminalScrollPage::class.java,
                        GitCli::class.java,
                        GitStatusService::class.java,
                        GitLog::class.java,
                        GitFileComparison::class.java,
                        GitBranches::class.java,
                        GitCommits::class.java,
                        GitRebases::class.java,
                        GitMerges::class.java,
                        GitPulls::class.java,
                        GitRewords::class.java,
                        GitRemotes::class.java,
                        RemoteSourceCache::class.java,
                        GitPush::class.java,
                        GitReviews::class.java,
                        GitReviewSource::class.java,
                        GitLogView::class.java,
                        ProjectWindows::class.java,
                        SystemBrowser::class.java,
                        HttpClientSession::class.java,
                        HttpFileViewer::class.java,
                        HttpEnvironmentFileViewer::class.java,
                        SavedPassphrases::class.java,
                        ProjectDataStore::class.java,
                        RecentProjects::class.java,
                        LegacyRecentProjects::class.java,
                        ProjectPicker::class.java,
                        GitTrustCheck::class.java,
                        GradleTrustCheck::class.java,
                        CargoTrustCheck::class.java,
                        CargoSettings::class.java,
                        GradleSession::class.java,
                        CommandRunSession::class.java,
                        ArgumentHistories::class.java,
                        GradleKotlinFileViewer::class.java,
                        CargoFileViewer::class.java,
                        GradleGroovyFileViewer::class.java,
                        ShellScriptFileViewer::class.java,
                        TrustedProjects::class.java,
                        LegacyTrustDecisions::class.java,
                        ScratchFiles::class.java,
                        Todos::class.java,
                        SavedColors::class.java,
                        BarcodeOptionsStore::class.java,
                        DockerSettings::class.java,
                        DockerSettingsPage::class.java,
                        ComposeFileViewer::class.java,
                        DockerfileBuildViewer::class.java,
                        DockerBuildStore::class.java,
                        ConnectionStore::class.java,
                        PasswordCache::class.java,
                        QueryHistory::class.java,
                        DatabasesSettings::class.java,
                        DatabasesSettingsPage::class.java,
                        Databases::class.java,
                        Secrets::class.java,
                        OsNotifications::class.java,
                        Diagnostics::class.java,
                        SecretsSettingsPage::class.java,
                        MediaPreferences::class.java,
                        SoftWrap::class.java,
                        StatusLineChoices::class.java,
                        LivePreview::class.java,
                        PlaybackCoordinator::class.java,
                        MediaFileViewer::class.java,
                        EpubFileViewer::class.java,
                        PdfFileViewer::class.java,
                        SpeechEngines::class.java,
                        KokoroEngine::class.java,
                        SpeechPreferences::class.java,
                        MinesweeperPreferences::class.java,
                        GameZoomPreferences::class.java,
                        WordGuessPreferences::class.java,
                        DoublesPreferences::class.java,
                        SudokuPreferences::class.java,
                        SolitairePreferences::class.java,
                        OrbitGuardPreferences::class.java,
                        BlockBreakerPreferences::class.java,
                        MiniGolfPreferences::class.java,
                        PipePuzzlePreferences::class.java,
                        ModelStore::class.java,
                        ModelInstaller::class.java,
                        SpeechSettingsPage::class.java,
                        OpusMtEngine::class.java,
                        TranslationEngine::class.java,
                        DownloadSizes::class.java,
                        LanguageDetector::class.java,
                        dev.sluide.localmodels.ModelInstaller::class.java,
                        TranslationPreferences::class.java,
                        TranslationSettingsPage::class.java,
                        TySpec::class.java,
                        TyUpdates::class.java,
                        PythonSettingsPage::class.java,
                        // Counted, not created: the page needs the rust-analyzer installer and the settings, whose
                        // creation reads settings.properties. Its logic is in RustSettingsPageModelTest.
                        RustAnalyzerUpdates::class.java,
                        RustSettingsPage::class.java,
                        // Counted, not created: the spec needs TypeScriptInstaller and TypeScriptSettings, whose creation
                        // reads settings.properties. Its logic is in TypeScriptSpecTest.
                        TypeScriptSpec::class.java,
                        TypeScriptUpdates::class.java,
                        TypeScriptSettingsPage::class.java,
                        // Counted, not created: the spec needs the jdtls installer, whose creation reads settings.properties
                        // and the installed tools. Its logic is in JdtlsSpecTest.
                        JdtlsSpec::class.java,
                        JdtlsUpdates::class.java,
                        MavenTrustCheck::class.java,
                        JavaSettingsPage::class.java,
                        JavaProjectSettings::class.java,
                        JavaProjectSettingsPage::class.java,
                        ProjectSettingsOpeners::class.java,
                        OutputIgnoreChecks::class.java,
                        InstallPrompts::class.java,
                        CodeIntelligenceWiring::class.java,
                        JsonYamlContribution::class.java,
                        MarkdownEditingContribution::class.java,
                        AsciidocEditingContribution::class.java,
                        JdtlsLogContribution::class.java,
                        HttpCompletionContribution::class.java,
                        JShellCompletionContribution::class.java,
                        CrateHintsContribution::class.java,
                        RustTestsContribution::class.java,
                        PythonTestsContribution::class.java,
                        FindInFilesWiring::class.java,
                        JShellWiring::class.java,
                        EditorSettingsPage::class.java,
                        LibraryCodeExtension::class.java,
                        JdtlsLogExtension::class.java,
                        LibraryCodeSettings::class.java,
                        EncryptedFiles::class.java,
                        EncryptedFileViewer::class.java,
                        EncryptedFilesSettings::class.java,
                        EncryptedFilesSettingsPage::class.java,
                        ClipboardTextTypes::class.java,
                        ResourceMonitor::class.java,
                    )
                for (type in types) {
                    assertEquals(1, context.getBeanNamesForType(type).size, "bean of type ${type.simpleName}")
                }
                // The store is created with its migration beans (no cycle); creating beans does no I/O, so nothing
                // reads or writes ~/.sluide here (the migration runs on the store's first access).
                context.getBean(RecentProjects::class.java)
                context.getBean(TrustedProjects::class.java)
                // Two constructors: Spring takes the @Autowired one; creating it does not touch the secret store.
                context.getBean(Secrets::class.java)
                // Two constructors as well; creating it loads no native library and starts no thread.
                context.getBean(OsNotifications::class.java)
                // Two constructors as well; creating it reads nothing (shared.json is read on first use).
                context.getBean(MediaPreferences::class.java)
                // Two constructors: Spring takes the @Autowired one; creating it starts no recorder thread.
                context.getBean(ResourceMonitor::class.java)
                context.getBean(SoftWrap::class.java)
                // A singleton definition: all windows get one instance.
                assertTrue(context.beanFactory.getBeanDefinition("statusLineChoices").isSingleton)
                context.getBean(LivePreview::class.java)
                // Built from every module's highlighters; a language id two of them contribute would fail here.
                assertSame(CoreHighlighters.kotlin, context.getBean(SyntaxHighlighters::class.java).forLanguage("kt"))
                // Built from every module's fence renderers; a language two of them draw would fail here.
                val fences = context.getBean(FenceRenderers::class.java)
                assertIs<PlantUmlFenceRenderer>(fences.forLanguage("puml"))
                assertIs<MermaidFenceRenderer>(fences.forLanguage("mermaid"))
                // In this order (their @Order) in the registry, so an export lists PlantUML's problems before Mermaid's.
                assertEquals(
                    listOf(PlantUmlFenceRenderer::class, MermaidFenceRenderer::class),
                    context
                        .getBeanProvider(FenceRenderer::class.java)
                        .orderedStream()
                        .map { it::class }
                        .toList(),
                )
                // The notebook viewer takes the Markdown bean as an optional parameter: without it, Markdown cells would
                // show as text and nothing else would notice.
                val notebook =
                    """{"cells":[{"cell_type":"markdown","source":["# Hi"]}],"metadata":{},"nbformat":4,"nbformat_minor":5}"""
                val page = context.getBean(NotebookFileViewer::class.java).testPage(notebook, dir)
                assertEquals("Hi", Jsoup.parse(page).selectFirst(".cell.markdown h1")?.text())
                // The @Autowired no-argument constructor takes the default jdtls workspaces root; no Path bean is looked up.
                context.getBean(JdtlsLogExtension::class.java)
                // Takes the SettingsStore; reads settings.properties on first use only.
                context.getBean(LibraryCodeSettings::class.java)
                // The cheap speech beans; KokoroEngine and the speech settings page are left out (they read the
                // user's settings and the model), covered by the real-app check.
                context.getBean(ModelStore::class.java)
                context.getBean(ModelInstaller::class.java)
                context.getBean(SpeechPreferences::class.java)
                context.getBean(MinesweeperPreferences::class.java)
                context.getBean(GameZoomPreferences::class.java)
                context.getBean(WordGuessPreferences::class.java)
                context.getBean(DoublesPreferences::class.java)
                context.getBean(SudokuPreferences::class.java)
                context.getBean(SpeechEngines::class.java)
                // The translation beans are cheap: the engine loads a model on first use, Lingua on the first detection.
                context.getBean(OpusMtEngine::class.java)
                context.getBean(LanguageDetector::class.java)
                context.getBean(dev.sluide.localmodels.ModelInstaller::class.java)
                context.getBean(TranslationPreferences::class.java)
                // Every window has its own instance of these (ADR 0014).
                val windowTypes =
                    listOf(
                        MainWindow::class.java,
                        ProjectService::class.java,
                        FileExplorerView::class.java,
                        EditorArea::class.java,
                        Terminals::class.java,
                        DockerSandbox::class.java,
                        GitStatusService::class.java,
                        GitLogView::class.java,
                        Reviews::class.java,
                        HttpClientSession::class.java,
                        GradleSession::class.java,
                        CommandRunSession::class.java,
                        ProjectTrust::class.java,
                        BackgroundTasks::class.java,
                        ProjectSettings::class.java,
                        FolderRegistrations::class.java,
                        JavaProjectSettingsPage::class.java,
                        CargoToolchains::class.java,
                        // Per window: it looks for cargo with the window's CargoToolchains.
                        RustAnalyzerSpec::class.java,
                        CargoSession::class.java,
                        CargoViews::class.java,
                        CrateVersionChecks::class.java,
                        TestRuns::class.java,
                        RustTests::class.java,
                        RustTestLauncher::class.java,
                        PythonTests::class.java,
                        PythonTestLauncher::class.java,
                        TodoPanel::class.java,
                        Coloring::class.java,
                        Barcodes::class.java,
                        Codecs::class.java,
                        Converting::class.java,
                        ReadAloud::class.java,
                        Translate::class.java,
                        DockerSession::class.java,
                        Docker::class.java,
                        Databases::class.java,
                        Minesweeper::class.java,
                        WordGuess::class.java,
                        Doubles::class.java,
                        Sudoku::class.java,
                        Solitaire::class.java,
                        OrbitGuard::class.java,
                        BlockBreaker::class.java,
                        MiniGolf::class.java,
                        PipePuzzle::class.java,
                        CodeIntelligenceWiring::class.java,
                        JsonYamlContribution::class.java,
                        MarkdownEditingContribution::class.java,
                        AsciidocEditingContribution::class.java,
                        JdtlsLogContribution::class.java,
                        HttpCompletionContribution::class.java,
                        JShellCompletionContribution::class.java,
                        CrateHintsContribution::class.java,
                        RustTestsContribution::class.java,
                        PythonTestsContribution::class.java,
                        FindInFilesWiring::class.java,
                        JShellWiring::class.java,
                        ThoreauMcp::class.java,
                        McpProjectSettingsPage::class.java,
                    )
                val scoped =
                    context.beanFactory.beanDefinitionNames.filter {
                        context.beanFactory.getBeanDefinition(it).scope == WINDOW_SCOPE
                    }
                assertEquals(
                    windowTypes.map { context.getBeanNamesForType(it).single() }.toSet(),
                    scoped.toSet(),
                )
                // WindowTools gets the games through List<Game>: every game bean is a Game (ADR 0208).
                val gameClasses =
                    listOf(
                        Minesweeper::class.java,
                        WordGuess::class.java,
                        Doubles::class.java,
                        Sudoku::class.java,
                        Solitaire::class.java,
                        OrbitGuard::class.java,
                        BlockBreaker::class.java,
                        MiniGolf::class.java,
                        PipePuzzle::class.java,
                    )
                assertEquals(
                    gameClasses.map { context.getBeanNamesForType(it).single() }.toSet(),
                    context.getBeanNamesForType(Game::class.java).toSet(),
                )
                // The Converting tool gets the format families of all modules through its generic list parameter.
                val familiesParameter =
                    MethodParameter(
                        Converting::class.java.getConstructor(
                            List::class.java,
                            FontSettings::class.java,
                            SyntaxHighlighters::class.java,
                        ),
                        0,
                    )
                val families =
                    context.autowireCapableBeanFactory.resolveDependency(
                        DependencyDescriptor(familiesParameter, true),
                        null,
                    )
                assertEquals(
                    "Data",
                    (families as List<*>).map { (it as FormatFamily<*>).name }.first(),
                    "the built-in family first",
                )
                // The window's text type detector has Converting's data formats from the real families (ADR 0187).
                val textTypes = context.getBean(ClipboardTextTypes::class.java).detector
                assertEquals(TextTypes.byExtension("json"), textTypes.detect("{\"a\": 1}"), "JSON")
                assertEquals(TextTypes.byExtension("yaml"), textTypes.detect("server:\n  port: 8080\n"), "YAML")
                assertEquals(TextTypes.PLAIN_TEXT, textTypes.detect("Note: buy milk\nTodo: call mom"), "a note")
                assertEquals(
                    TextTypes.byExtension("sh"),
                    textTypes.detect("curl -X POST https://example.com -d 'a=1'"),
                    "a one-line curl command",
                )
                assertEquals(TextTypes.byExtension("http"), textTypes.detect("GET https://example.com"), "a request")
                assertEquals(
                    TextTypes.byExtension("sh"),
                    textTypes.detect("# fetch the users\ncurl https://example.com/users"),
                    "a curl command after a comment",
                )
                assertEquals(
                    TextTypes.byExtension("http"),
                    textTypes.detect("GET /api/users HTTP/1.1\nHost: example.com"),
                    "a raw request",
                )
                // AsciiDoc documents with attribute entries stay AsciiDoc against the real data detection.
                val adocReadme =
                    "= Thoreau\nJane Doe <jane@example.org>\nv1.2.0, 2026-12-01\n:toc: left\n:icons: font\n" +
                        ":source-highlighter: rouge\n\nA lightweight IDE.\n\n== Getting started\n\n" +
                        "[source,bash]\n----\n./gradlew :ide:bootJar\n----\n\nNOTE: Java 25 is required.\n"
                val adocNotes =
                    "= Release notes 2.4\n:revnumber: 2.4\n:imagesdir: images\n\n[[highlights]]\n== Highlights\n\n" +
                        "TIP: Press F1 for help.\n\n. Open a project\n. Run the migration\n"
                val adocDesign =
                    "= Design note\n\n== Problem\n\nStarting the editor takes too long.\n\n[#approach]\n" +
                        "== Approach\n\n____\nMeasure first, then change.\n____\n"
                listOf(adocReadme, adocNotes, adocDesign).forEachIndexed { index, adoc ->
                    assertEquals(TextTypes.byExtension("adoc"), textTypes.detect(adoc), "AsciiDoc sample $index")
                }
                val prose =
                    mapOf(
                        "a bare URL" to "https://example.com/docs/getting-started",
                        "two URLs" to "https://example.com/a\nhttps://example.com/b",
                        "Curl prose" to "Curl up with a good book tonight.",
                        "GET prose" to "GET milk and eggs on the way home",
                        "curl and a dash" to "curl - the tool everybody uses",
                        "GET and words" to "GET https://example.com is what I tried, it failed",
                        "a path alone" to "GET /home",
                        "two comma lines" to "Hello, world\nHow are you, friend",
                        "a letter" to "Hi Anna,\nthanks for the update, I will look at it tomorrow\nBest, Tom",
                        "an address" to "John Smith, 12 Main St\nSpringfield, IL 62701",
                        "an indented note" to "Todo:\n  call mom\n  buy milk",
                        "a list" to "- milk\n- eggs\n- bread",
                    )
                for ((label, text) in prose) {
                    assertEquals(TextTypes.PLAIN_TEXT, textTypes.detect(text), label)
                }
                assertEquals(
                    TextTypes.byExtension("tsv"),
                    textTypes.detect("Item\tStatus\tComment\nA\tdone\tLooks good.\nB\topen\tNeeds work!"),
                    "a spreadsheet range with sentences",
                )
                assertEquals(
                    TextTypes.byExtension("yaml"),
                    textTypes.detect("script: |\n  echo hi\n  echo there"),
                    "a block scalar",
                )
                // Needs no JavaFX toolkit, so the viewer chain can be created for real.
                val viewers = context.getBean(FileViewers::class.java).viewers
                assertEquals(context.getBeansOfType(FileViewer::class.java).size, viewers.size, "all viewers are asked")
                assertIs<DefaultTextFileViewer>(viewers.last())
                // The HTTP client's environment files get its editor, other JSON files the JSON viewer (ADR 0057).
                val fileViewers = context.getBean(FileViewers::class.java)
                for (name in listOf("http-client.env.json", "http-client.private.env.json", "other.json")) {
                    dir.resolve(name).writeText("{}")
                }
                assertIs<HttpEnvironmentFileViewer>(fileViewers.viewerFor(dir.resolve("http-client.env.json")))
                assertIs<HttpEnvironmentFileViewer>(fileViewers.viewerFor(dir.resolve("http-client.private.env.json")))
                assertIs<JsonFileViewer>(fileViewers.viewerFor(dir.resolve("other.json")))
                // Compose files get the Compose view by name and name pattern, other YAML files the YAML preview
                // (ADR 0119).
                val compose =
                    listOf("compose.yaml", "docker-compose.yml", "docker-compose.prod.yml", "compose.override.yaml")
                for (name in compose + "other.yml") dir.resolve(name).writeText("services: {}\n")
                for (name in compose) assertIs<ComposeFileViewer>(fileViewers.viewerFor(dir.resolve(name)), name)
                assertIs<YamlFileViewer>(fileViewers.viewerFor(dir.resolve("other.yml")))
                // Dockerfiles get the Build view; Dockerfile.<x> loses to the viewer for .x.
                val dockerfiles = listOf("Dockerfile", "Containerfile", "Dockerfile.dev", "app.Dockerfile")
                for (name in dockerfiles + "Dockerfile.md" + "Dockerfile.dockerignore") {
                    dir.resolve(name).writeText("FROM alpine\n")
                }
                for (name in dockerfiles) {
                    assertIs<DockerfileBuildViewer>(
                        fileViewers.viewerFor(dir.resolve(name)),
                        name,
                    )
                }
                assertIs<MarkdownFileViewer>(fileViewers.viewerFor(dir.resolve("Dockerfile.md")))
                // Cargo.toml gets the Cargo view by name, beating TOML's extension; Cargo.lock stays TOML (ADR 0216).
                for (name in listOf("Cargo.toml", "Cargo.lock")) dir.resolve(name).writeText("[package]\n")
                assertIs<CargoFileViewer>(fileViewers.viewerFor(dir.resolve("Cargo.toml")))
                assertIs<TomlFileViewer>(fileViewers.viewerFor(dir.resolve("Cargo.lock")))
                assertIs<IgnoreFileViewer>(fileViewers.viewerFor(dir.resolve("Dockerfile.dockerignore")))
                // Encrypted files get their viewer by the last extension, which shows the inner type's content viewer
                // (ADR 0162); the file is binary, so no text viewer may take it.
                dir.resolve("notes.md.sluenc").writeBytes(byteArrayOf(0, 1, 2, -1))
                assertIs<EncryptedFileViewer>(fileViewers.viewerFor(dir.resolve("notes.md.sluenc")))
                assertIs<MarkdownFileViewer>(fileViewers.contentViewerFor("notes.md"))
                dir.resolve("guide.adoc").writeText("= Guide\n")
                assertIs<AsciidocFileViewer>(fileViewers.viewerFor(dir.resolve("guide.adoc")))
                dir.resolve("notes.adoc.sluenc").writeBytes(byteArrayOf(0, 1, 2, -1))
                assertIs<EncryptedFileViewer>(fileViewers.viewerFor(dir.resolve("notes.adoc.sluenc")))
                assertIs<AsciidocFileViewer>(fileViewers.contentViewerFor("notes.adoc"))
                // An EPUB is a zip: only the ebook reader may take it, not the text viewer.
                dir.resolve("book.epub").writeBytes(byteArrayOf(80, 75, 3, 4, 0))
                assertIs<EpubFileViewer>(fileViewers.viewerFor(dir.resolve("book.epub")))
                // A PDF is binary: only the PDF viewer may take it, not the text viewer.
                dir.resolve("paper.pdf").writeBytes("%PDF-1.7\n".toByteArray() + byteArrayOf(0, -1, -2))
                assertIs<PdfFileViewer>(fileViewers.viewerFor(dir.resolve("paper.pdf")))
            }
    }
}
