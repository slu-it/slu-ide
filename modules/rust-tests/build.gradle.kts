plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars. Only
    // javafx.graphics: RustTests hops to the FX thread with Platform.runLater and has no controls (ADR 0217).
    version = libs.versions.javafx.get()
    modules("javafx.graphics")
}

dependencies {
    // Deliberate module API dependency: a launch carries a TestRunRequest, and RustTests opens sources through
    // TestRuns' openFile (ADR 0217).
    api(project(":modules:test-runs"))
    // Deliberate module API dependency: RustTests' public constructor takes the window's CargoViews; the launch states
    // are CargoSession's CargoLoad, the path mapping reads the CargoWorkspace, and the command line is
    // CargoCommands.commandLine (ADR 0216, 0217).
    api(project(":modules:cargo"))
    // Deliberate module API dependency: RustTests' public constructor takes CargoSettings (the cargo path); the roots
    // and the coverage are CargoRoots and CargoCoverage.
    api(project(":modules:rust-common"))
    // The lookups run on a NamedThreads executor.
    implementation(project(":modules:background-tasks"))
    // RustTests is a Spring @Component of the window scope.
    implementation(libs.spring.context)
}
