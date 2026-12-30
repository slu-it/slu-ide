package dev.sluide.ide

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.barcodes.BarcodeOptionsStore
import dev.sluide.barcodes.Barcodes
import dev.sluide.cargo.session.CargoSession
import dev.sluide.cargo.versions.CrateHintsContribution
import dev.sluide.cargo.versions.CrateVersionChecks
import dev.sluide.cargo.versions.CratesIndex
import dev.sluide.cargo.view.CargoViews
import dev.sluide.codecs.Codecs
import dev.sluide.codereview.Reviews
import dev.sluide.coloring.Coloring
import dev.sluide.coloring.SavedColors
import dev.sluide.commandruns.CommandRunSession
import dev.sluide.converting.Converting
import dev.sluide.databases.Databases
import dev.sluide.databases.connect.ConnectionStore
import dev.sluide.databases.connect.PasswordCache
import dev.sluide.databases.settings.DatabasesSettings
import dev.sluide.databases.sql.QueryHistory
import dev.sluide.diagnostics.Diagnostics
import dev.sluide.docker.Docker
import dev.sluide.docker.DockerSession
import dev.sluide.docker.run.DockerRunStore
import dev.sluide.dockersandbox.DockerSandbox
import dev.sluide.editors.area.EditorArea
import dev.sluide.editors.core.library.LibraryCodeExtension
import dev.sluide.editors.intelligence.InstallPrompts
import dev.sluide.editors.java.JdtlsLogContribution
import dev.sluide.editors.java.JdtlsLogExtension
import dev.sluide.editors.jsonyaml.JsonYamlContribution
import dev.sluide.editors.markdown.MarkdownEditingContribution
import dev.sluide.fileexplorer.FileExplorerView
import dev.sluide.games.blockbreaker.BlockBreaker
import dev.sluide.games.blockbreaker.BlockBreakerPreferences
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
import dev.sluide.git.GitRewords
import dev.sluide.git.GitStashes
import dev.sluide.gitlog.GitLogView
import dev.sluide.gradle.GradleSession
import dev.sluide.httpclient.HttpClientSession
import dev.sluide.httpclient.completion.HttpCompletionContribution
import dev.sluide.ide.clipboard.ClipboardTextTypes
import dev.sluide.ide.codeintelligence.CodeIntelligenceWiring
import dev.sluide.ide.editors.AllHighlighters
import dev.sluide.ide.find.FindInFilesWiring
import dev.sluide.ide.jshell.JShellWiring
import dev.sluide.ide.speech.NoSpeechEngine
import dev.sluide.ide.translation.NoLanguageDetector
import dev.sluide.ide.translation.NoTranslationEngine
import dev.sluide.ide.translation.noModelInstaller
import dev.sluide.jshell.completion.JShellCompletionContribution
import dev.sluide.librarycode.LibraryCodeSettings
import dev.sluide.mcp.ThoreauMcp
import dev.sluide.media.PlaybackCoordinator
import dev.sluide.osnotifications.OsNotifications
import dev.sluide.pythontests.PythonTestLauncher
import dev.sluide.pythontests.PythonTestsContribution
import dev.sluide.pythontests.pythonTestsWritingTo
import dev.sluide.rustcommon.CargoToolchains
import dev.sluide.rusttests.RustTestLauncher
import dev.sluide.rusttests.RustTests
import dev.sluide.secrets.Secrets
import dev.sluide.settings.ProjectSettings
import dev.sluide.settings.SettingsPages
import dev.sluide.settings.SettingsStore
import dev.sluide.settings.ThemeSettings
import dev.sluide.settings.ThemedWindows
import dev.sluide.settings.pages.FontsPage
import dev.sluide.speech.ReadAloud
import dev.sluide.speech.SpeechPreferences
import dev.sluide.speech.engine.SpeechEngines
import dev.sluide.speech.install.ModelInstaller
import dev.sluide.speech.install.ModelStore
import dev.sluide.testruns.TestRuns
import dev.sluide.todos.TodoPanel
import dev.sluide.translation.Translate
import dev.sluide.translation.TranslationPreferences
import java.util.concurrent.CompletableFuture

/** A main window whose sandboxes count `sbx` as installed once [sbxInstalled] completes with `true`. */
internal fun MainWindowUiFixture.mainWindow(
    projectService: ProjectService,
    fileExplorer: FileExplorerView,
    editorArea: EditorArea,
    sbxInstalled: CompletableFuture<Boolean>,
): MainWindow {
    val tasks = BackgroundTasks().also(backgroundTasks::add)
    val commandRuns = CommandRunSession(terminals, tasks, argumentHistories).also(commandRunSessions::add)
    val dockerSession = DockerSession(dockerSettings).also(dockerSessions::add)
    val jsonYaml = JsonYamlContribution(jsonSchemas, tasks).also(jsonYamls::add)
    val crateChecks =
        CrateVersionChecks.forTests(
            tasks,
            CratesIndex { uri ->
                crateIndexRequests += uri
                crateIndexAnswer(uri)
            },
        )
    val views =
        CargoViews(
            CargoSession(projectTrust, CargoToolchains(cargoSettings)),
            projectTrust,
            commandRuns,
            cargoSettings,
            crateChecks,
        ).also(cargoViews::add)
    val testRuns = TestRuns(tasks).also(testRunsOfWindows::add)
    val rustTests = RustTests(views, testRuns).also(rustTestsOfWindows::add)
    val pythonTests =
        pythonTestsWritingTo(testRuns, home.resolve(".sluide/cache/pytest-runner")).also(pythonTestsOfWindows::add)
    val pythonLauncher = PythonTestLauncher(pythonTests, testRuns).also(pythonLaunchersOfWindows::add)
    val codeIntelligence =
        CodeIntelligenceWiring(
            emptyList(),
            projectService,
            projectTrust,
            watcher,
            InstallPrompts(projectData),
            LibraryCodeSettings(SettingsStore(settingsDir.resolve("settings.properties"))),
            fileViewers,
            fontSettings,
            editorArea,
            listOf(
                JdtlsLogContribution(JdtlsLogExtension()),
                jsonYaml,
                PythonTestsContribution(pythonTests, pythonLauncher),
                HttpCompletionContribution(),
                CrateHintsContribution(crateChecks),
                JShellCompletionContribution(),
                MarkdownEditingContribution(projectData, tasks),
            ),
        ).also(codeIntelligences::add)
    return MainWindow(
        projectService,
        fileExplorer,
        editorArea,
        terminals,
        DockerSandbox(terminals, home, shellEnvironment, sbxInstalled).also(dockerSandboxes::add),
        ThoreauMcp(projectData).also(thoreauMcps::add),
        // The tests that notify while the window is not focused replace WindowMcp.sendOsNotification.
        OsNotifications(),
        gitStatus,
        GitLogView(
            GitLog(git),
            GitBranches(git),
            GitCommits(git),
            GitRebases(git),
            GitMerges(git),
            GitPulls(git, GitRebases(git)),
            GitRewords(git),
            GitRemotes(git),
            GitPush(git),
            GitStashes(git),
            tasks,
        ).also(gitLogViews::add),
        fileViewers,
        SettingsPages(listOf(FontsPage(fontSettings))),
        ThemedWindows(ThemeSettings(SettingsStore(settingsDir.resolve("settings.properties")))),
        projectWindows,
        HttpClientSession(tasks, savedPassphrases).also(httpSessions::add),
        recentProjects,
        projectTrust,
        tasks,
        scratchFiles,
        encryptedFiles,
        SystemBrowser(),
        remoteSourceCache,
        GitRemotes(git),
        GradleSession(projectTrust, commandRuns).also(gradleSessions::add),
        views,
        commandRuns,
        projectData,
        TodoPanel(todos).also(todoPanels::add),
        fontSettings,
        AllHighlighters.registry,
        Coloring(SavedColors(projectData)).also(colorings::add),
        Codecs(),
        Converting(convertingFamilies, fontSettings, AllHighlighters.registry).also(convertings::add),
        ClipboardTextTypes(convertingFamilies),
        // An engine that is never ready: no test synthesizes or opens a sound line.
        ReadAloud(
            SpeechEngines(listOf(NoSpeechEngine)),
            SpeechPreferences(projectData),
            PlaybackCoordinator(),
            ModelInstaller(ModelStore(settingsDir.resolve("models"))),
            tasks,
            fontSettings,
        ).also(readAlouds::add),
        // An engine without a route and an installer without files: no test loads or downloads a model.
        Translate(
            NoTranslationEngine,
            NoLanguageDetector,
            noModelInstaller(settingsDir.resolve("translation-models")),
            NoTranslationEngine,
            tasks,
            TranslationPreferences(projectData),
            fontSettings,
        ).also(translates::add),
        Barcodes(BarcodeOptionsStore(projectData)).also(barcodes::add),
        LibraryCodeExtension(LibraryCodeSettings(SettingsStore(settingsDir.resolve("settings.properties")))),
        jsonYaml,
        GitFileComparison(git),
        Docker(dockerSession, terminals, tasks, DockerRunStore(projectData)).also(dockers::add),
        dockerSession,
        Databases(
            ConnectionStore(projectData),
            PasswordCache(),
            QueryHistory(),
            DatabasesSettings(SettingsStore(settingsDir.resolve("settings.properties"))),
            tasks,
            AllHighlighters.registry,
            fontSettings,
            // Creating it touches no secret store; nothing here saves a password.
            Secrets(),
        ).also(databases::add),
        listOf(
            Minesweeper(MinesweeperPreferences(projectData), gameZoom).also(minesweepers::add),
            WordGuess(WordGuessPreferences(projectData), gameZoom).also(wordGuesses::add),
            Doubles(DoublesPreferences(projectData), gameZoom).also(doublesGames::add),
            Sudoku(SudokuPreferences(projectData), gameZoom).also(sudokuGames::add),
            Solitaire(SolitairePreferences(projectData), gameZoom).also(solitaireGames::add),
            OrbitGuard(OrbitGuardPreferences(projectData), gameZoom).also(orbitGuardGames::add),
            BlockBreaker(BlockBreakerPreferences(projectData), gameZoom).also(blockBreakerGames::add),
            MiniGolf(MiniGolfPreferences(projectData), gameZoom).also(miniGolfGames::add),
            PipePuzzle(PipePuzzlePreferences(projectData), gameZoom).also(pipePuzzleGames::add),
        ),
        // Only its folder and capturing flag are read; the tests replace the capture.
        Diagnostics(),
        resourceMonitor,
        softWrap,
        statusLineChoices,
        livePreview,
        codeIntelligence,
        FindInFilesWiring(fileExplorer, editorArea, codeIntelligence, fileViewers, fontSettings)
            .also(findInFilesWirings::add),
        JShellWiring(
            projectService,
            projectData,
            javaProjectSettings,
            projectSettingsOpeners,
            home,
            { jdk, onEvent -> jshellStartSession(jdk, onEvent) },
        ).also(jshellWirings::add),
        Reviews(reviewSource, fontSettings, projectData, fileViewers).also(reviewWindows::add),
        FolderRegistrations(
            ProjectSettings(projectSettingsPages).also(projectSettingsWindows::add),
            projectService,
            projectSettingsOpeners,
            outputIgnoreChecks,
            gitStatus,
        ),
        testRuns,
        rustTests,
        RustTestLauncher(rustTests, testRuns, views).also(launchersOfWindows::add),
        pythonTests,
        pythonLauncher,
    )
}
