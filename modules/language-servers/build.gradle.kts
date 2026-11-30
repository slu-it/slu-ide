plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
    // FakeLanguageServers and FakeServer: other modules' logic tests drive sessions over in-process fake servers.
    `java-test-fixtures`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // Server states and installer availability are JavaFX observables (base); results and states reach the FX thread
    // with Platform.runLater (graphics).
    modules("javafx.base", "javafx.graphics")
    // The test fixtures read the sessions' states too.
    configurations = arrayOf("implementation", "testFixturesImplementation")
}

dependencies {
    // Consumers use lsp4j's protocol types (positions, locations, completion items) through the session's API
    // (ADR 0142).
    api(libs.lsp4j)
    // Deliberate module API dependency: ServerInstaller.install takes the window's BackgroundTasks; process start,
    // trust waits, stderr readers and shutdown run on logged NamedThreads (ADR 0060, ADR 0061).
    api(project(":modules:background-tasks"))
    // Foundation to foundation: the project watch that feeds workspace/didChangeWatchedFiles watches the project's
    // folders one by one with the window's FileWatcher, which the LanguageServers constructor takes (ADR 0142).
    api(project(":modules:file-watcher"))
    // Foundation to foundation: every server process is labelled in ChildProcessLabels for the Resource Monitor
    // ("<spec name> language server" with the project's folder name); no public signature has its types.
    implementation(project(":modules:child-processes"))

    // The fixtures resolve lsp4j's Gson like the main code, from the Spring Boot BOM.
    testFixturesImplementation(platform(libs.spring.boot.dependencies))
}
