package dev.sluide.ide

import dev.sluide.cargo.versions.CrateVersionChecks
import dev.sluide.editors.area.EditorArea
import dev.sluide.editors.intelligence.CodeIntelligence
import dev.sluide.editors.jsonyaml.schema.SchemaUpdates
import dev.sluide.ide.codeintelligence.codeMenu
import dev.sluide.ide.codeintelligence.navigateMenu
import dev.sluide.ide.files.fileMenu
import dev.sluide.ide.find.FindInFilesEntry
import dev.sluide.ide.git.WindowGitLog
import dev.sluide.ide.help.WindowHelp
import dev.sluide.ide.tools.WindowTools
import dev.sluide.projects.RecentProjects
import javafx.beans.value.ObservableValue
import javafx.scene.control.MenuBar
import javafx.scene.control.MenuItem
import javafx.stage.Stage
import java.nio.file.Path

/**
 * The main window's menu bar, in the order File, View, Navigate, Code, Git, Terminal, Docker Sandbox, Tools, Services,
 * Games, Help. The window passes what the menus act on; [scratchItems] and [panels] are the items its parts add to
 * the File and View menus.
 */
internal fun mainMenuBar(
    stage: Stage,
    editorArea: EditorArea,
    scratchItems: List<MenuItem>,
    chooseFolder: () -> Unit,
    pickProject: () -> Unit,
    showSettings: () -> Unit,
    showProjectSettings: () -> Unit,
    projectSettingsAvailable: ObservableValue<Boolean>,
    recentProjects: RecentProjects,
    openRecent: (Path) -> Unit,
    canSelectOpened: ObservableValue<Boolean>,
    selectOpened: () -> Unit,
    panels: List<MenuItem>,
    intelligence: CodeIntelligence,
    schemaUpdates: SchemaUpdates,
    crateChecks: CrateVersionChecks,
    findInFiles: FindInFilesEntry,
    gitLog: WindowGitLog,
    tools: WindowTools,
    help: WindowHelp,
): MenuBar =
    MenuBar(
        fileMenu(
            editorArea = editorArea,
            scratchItems = scratchItems,
            chooseFolder = chooseFolder,
            pickProject = pickProject,
            showSettings = showSettings,
            showProjectSettings = showProjectSettings,
            projectSettingsAvailable = projectSettingsAvailable,
            stage = stage,
            recentProjects = recentProjects,
            openRecent = openRecent,
        ),
        viewMenu(
            editorArea = editorArea,
            canSelectOpened = canSelectOpened,
            selectOpenedFile = selectOpened,
            panels = panels,
        ),
        navigateMenu(intelligence, findInFiles, stage),
        codeMenu(intelligence, schemaUpdates, crateChecks, stage),
        gitLog.gitMenu(),
        tools.terminalMenu(stage),
        tools.dockerSandboxMenu(stage),
        tools.toolsMenu(),
        tools.servicesMenu(),
        tools.gamesMenu(),
        help.helpMenu(stage),
    )
