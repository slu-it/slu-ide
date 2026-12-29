plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars. The Cargo view
    // (dev.sluide.cargo.view) is JavaFX UI.
    version = libs.versions.javafx.get()
    modules("javafx.controls")
}

dependencies {
    // Deliberate module API dependency: CargoSession's public constructor takes the window's ProjectTrust (ADR 0053).
    api(project(":modules:project-trust"))
    // Deliberate module API dependency: CargoSession's public constructor takes the window's CargoToolchains, and its
    // views ask CargoCoverage and CargoRoots.
    api(project(":modules:rust-common"))
    // Deliberate module API dependency: CargoViews' public constructor takes the window's CommandRunSession; the Cargo
    // view runs cargo with a CommandRunner in a RunPane, and CargoCommands quotes every word with ShellWords (ADR 0088).
    api(project(":modules:command-runs"))
    // Deliberate module API dependency: CargoFileViewer is a public SourceFileViewer and NamedFileViewer showing a
    // CodeEditor highlighted with CoreHighlighters.toml (ADR 0047).
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: the crate version marks are a DiagnosticsSource and an IntelligenceContribution
    // to the window's code intelligence (ADR 0196, 0216), as http-client's completion is; api: the public contribution
    // bean exposes its types.
    api(project(":modules:editors:editor-intelligence"))
    // The session's thread is one of NamedThreads (ADR 0060).
    implementation(project(":modules:background-tasks"))
    // Reads the crates.io index's JSON lines and `cargo metadata`'s output. No version here: the Spring Boot BOM manages it.
    implementation(libs.jackson.databind)
    implementation(libs.spring.context)

    // CargoSessionSpringTest builds the session as Spring does, over a real ProjectTrust (TrustedProjects, a SettingsStore).
    testImplementation(project(":modules:settings"))
    // LogCapture (ADR 0186).
    testImplementation(project(":modules:test-support"))
    // CrateHintsContributionUiTest builds a window's code intelligence over FakeLanguageServers.
    testImplementation(testFixtures(project(":modules:language-servers")))
    // toolchainsWithoutCargo: CargoSessionSpringTest's CargoToolchains finds no cargo on any machine.
    testImplementation(testFixtures(project(":modules:rust-common")))
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    testImplementation(libs.richtextfx)
    // The TOML sample viewer that CargoFileViewerTest compares the Cargo viewer with, from editor-core's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
}
