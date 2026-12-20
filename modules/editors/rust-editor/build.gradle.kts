plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    modules("javafx.controls")
}

dependencies {
    // Deliberate module API dependency: the language server's installer is a ServerInstaller (ADR 0142), as ty's.
    api(project(":modules:language-servers"))
    // Deliberate module API dependency: rust-analyzer's install, update check, smoke test and settings page are the
    // shared server-tool layer's, configured for rust-analyzer (RustAnalyzerInstaller, RustAnalyzerUpdates,
    // RustSettings and RustSettingsPage extend its classes; ADR 0159).
    api(project(":modules:server-tools"))
    // Deliberate module API dependency: rust-analyzer's releases are ToolReleases with a Checksum and an
    // ArchiveFormat; its InstallState and InstalledTool are in RustAnalyzerInstaller's API (ADR 0143).
    api(project(":modules:local-models"))
    // Deliberate module API dependency: the viewer is a CodeFileViewer on the editor base, highlighted by
    // RSyntaxHighlighter (ADR 0203).
    api(project(":modules:editors:editor-core"))
    // Deliberate module dependency: the viewer states its comment syntax (CommentSyntax).
    implementation(project(":modules:text-editing"))
    // Deliberate module dependency: the rust-analyzer path and the check command are stored in settings.properties
    // (ADR 0008, ADR 0067).
    implementation(project(":modules:settings"))
    // Deliberate module dependency: the settings page shows CargoSettings, the cargo path shared with the Rust trust
    // check (a foundation module; docs/architecture.md, "Module rules"); the spec's id, files and status notification are
    // RUST_ANALYZER_ID, isRustSource and SERVER_STATUS, shared with rust-tests.
    implementation(project(":modules:rust-common"))
    implementation(libs.spring.context)

    // ServerToolFakes, HttpAnswer and the dialogs fake of the installer, update and settings page tests.
    testImplementation(testFixtures(project(":modules:server-tools")))
    // FakeLanguageServers and FakeServer: the spec's sessions run against rust-analyzer replayed from recordings.
    testImplementation(testFixtures(project(":modules:language-servers")))
    // LogCapture for the warning of a working folder that cannot be made.
    testImplementation(project(":modules:test-support"))
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}

tasks.test {
    // The real-rust-analyzer smoke test and RustAnalyzerRealTest run only with SLUIDE_TEST_RUST_ANALYZER: a set
    // variable means "check this rust-analyzer now", so the task is never up to date then (a cached run would keep the
    // skipped tests). The smoke test's ~/.sluide/tools/rust-analyzer fallback needs --rerun.
    inputs.property(
        "sluideTestRustAnalyzer",
        providers.environmentVariable("SLUIDE_TEST_RUST_ANALYZER").orElse(""),
    )
    outputs.upToDateWhen { System.getenv("SLUIDE_TEST_RUST_ANALYZER") == null }
}
