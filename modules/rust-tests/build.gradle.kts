plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars. The gutter's ▶ has a
    // tooltip and the editor's context menu gets MenuItems (ADR 0217).
    version = libs.versions.javafx.get()
    modules("javafx.controls")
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
    // and the coverage are CargoRoots and CargoCoverage; rust-analyzer's id and its files are RUST_ANALYZER_ID and
    // isRustSource.
    api(project(":modules:rust-common"))
    // Deliberate module API dependency: RustTestsContribution is a public IntelligenceContribution; the runnables are a
    // BindingFeature of rust-analyzer's bindings, added with CodeIntelligence.addBindingFeature (ADR 0145, 0217).
    api(project(":modules:editors:editor-intelligence"))
    // The runnables are asked through the binding's LanguageServerSession (requestJson, its ServerState).
    implementation(project(":modules:language-servers"))
    // The gutter column and the context menu items are added to an ExtensibleCodeEditor by a CodeEditorExtension.
    implementation(project(":modules:editors:editor-core"))
    // The gutter's ▶ is a Material Design 2 icon (ADR 0012).
    implementation(libs.ikonli.javafx)
    implementation(libs.ikonli.materialdesign2)
    // The lookups run on a NamedThreads executor.
    implementation(project(":modules:background-tasks"))
    // RustTests is a Spring @Component of the window scope.
    implementation(libs.spring.context)

    // RustTestsContributionUiTest binds Rust editors to a fake rust-analyzer that replays the recorded runnables.
    testImplementation(testFixtures(project(":modules:language-servers")))
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
