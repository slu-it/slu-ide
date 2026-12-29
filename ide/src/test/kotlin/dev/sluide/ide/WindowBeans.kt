package dev.sluide.ide

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.barcodes.Barcodes
import dev.sluide.cargo.session.CargoSession
import dev.sluide.cargo.versions.CrateHintsContribution
import dev.sluide.cargo.versions.CrateVersionChecks
import dev.sluide.cargo.view.CargoViews
import dev.sluide.codecs.Codecs
import dev.sluide.codereview.Reviews
import dev.sluide.coloring.Coloring
import dev.sluide.commandruns.CommandRunSession
import dev.sluide.converting.Converting
import dev.sluide.databases.Databases
import dev.sluide.docker.Docker
import dev.sluide.docker.DockerSession
import dev.sluide.dockersandbox.DockerSandbox
import dev.sluide.editors.area.EditorArea
import dev.sluide.editors.core.library.LibraryCodeExtension
import dev.sluide.editors.java.JdtlsLogContribution
import dev.sluide.editors.java.JdtlsLogExtension
import dev.sluide.editors.jsonyaml.JsonYamlContribution
import dev.sluide.editors.markdown.MarkdownEditingContribution
import dev.sluide.fileexplorer.FileExplorerView
import dev.sluide.games.blockbreaker.BlockBreaker
import dev.sluide.games.doubles.Doubles
import dev.sluide.games.minesweeper.Minesweeper
import dev.sluide.games.minigolf.MiniGolf
import dev.sluide.games.orbitguard.OrbitGuard
import dev.sluide.games.pipepuzzle.PipePuzzle
import dev.sluide.games.solitaire.Solitaire
import dev.sluide.games.sudoku.Sudoku
import dev.sluide.games.wordguess.WordGuess
import dev.sluide.git.GitStatusService
import dev.sluide.gitlog.GitLogView
import dev.sluide.gradle.GradleSession
import dev.sluide.httpclient.HttpClientSession
import dev.sluide.httpclient.completion.HttpCompletionContribution
import dev.sluide.ide.codeintelligence.CodeIntelligenceWiring
import dev.sluide.ide.find.FindInFilesWiring
import dev.sluide.ide.jshell.JShellWiring
import dev.sluide.jshell.completion.JShellCompletionContribution
import dev.sluide.librarycode.LibraryCodeSettings
import dev.sluide.mcp.ThoreauMcp
import dev.sluide.projecttrust.ProjectTrust
import dev.sluide.pythontests.PythonTestLauncher
import dev.sluide.pythontests.PythonTests
import dev.sluide.rustcommon.CargoToolchains
import dev.sluide.rusttests.RustTestLauncher
import dev.sluide.rusttests.RustTests
import dev.sluide.settings.ProjectSettings
import dev.sluide.speech.ReadAloud
import dev.sluide.terminal.Terminals
import dev.sluide.testruns.TestRuns
import dev.sluide.todos.TodoPanel
import dev.sluide.translation.Translate

/** The window-scoped beans of an application context, as in the application (ProjectWindowsUiTest). */
internal val WINDOW_BEANS: Array<Class<*>> =
    arrayOf(
        MainWindow::class.java,
        ProjectService::class.java,
        FileExplorerView::class.java,
        EditorArea::class.java,
        Terminals::class.java,
        DockerSandbox::class.java,
        ThoreauMcp::class.java,
        GitStatusService::class.java,
        GitLogView::class.java,
        Reviews::class.java,
        HttpClientSession::class.java,
        GradleSession::class.java,
        CargoToolchains::class.java,
        CargoSession::class.java,
        CargoViews::class.java,
        CrateVersionChecks::class.java,
        TestRuns::class.java,
        RustTests::class.java,
        RustTestLauncher::class.java,
        PythonTests::class.java,
        PythonTestLauncher::class.java,
        CommandRunSession::class.java,
        ProjectTrust::class.java,
        BackgroundTasks::class.java,
        ProjectSettings::class.java,
        FolderRegistrations::class.java,
        TodoPanel::class.java,
        Coloring::class.java,
        Barcodes::class.java,
        Codecs::class.java,
        Converting::class.java,
        ReadAloud::class.java,
        Translate::class.java,
        LibraryCodeExtension::class.java,
        JdtlsLogExtension::class.java,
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
        JdtlsLogContribution::class.java,
        HttpCompletionContribution::class.java,
        JShellCompletionContribution::class.java,
        CrateHintsContribution::class.java,
        FindInFilesWiring::class.java,
        JShellWiring::class.java,
        LibraryCodeSettings::class.java,
    )
