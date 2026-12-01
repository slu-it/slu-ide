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
    // Deliberate module API dependency, in the editor family: CodeIntelligence is a CodeEditorExtension, and its
    // features work through ExtensibleCodeEditor (ADR 0108, ADR 0141, ADR 0145).
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency on a foundation module: a FormatRequest carries the editor's IndentStyle, and a
    // format result is shrunk to the part that differs with TextReplacement (ADR 0198).
    api(project(":modules:text-editing"))
    // Deliberate module API dependency: CodeIntelligence takes the window's LanguageServers, and the features use
    // lsp4j's protocol types through the sessions (ADR 0142, ADR 0145).
    api(project(":modules:language-servers"))
    // Deliberate module dependency: Install in the banner shows the download as a row of the window's BackgroundTasks;
    // Don't Ask Again is written on a logged NamedThreads thread (ADR 0060, ADR 0061).
    implementation(project(":modules:background-tasks"))
    // Deliberate module API dependency: Don't Ask Again of the install banner is kept per language in the shared data
    // file (field `codeIntelligence`); InstallPrompts takes the ProjectDataStore (ADR 0101, ADR 0145).
    api(project(":modules:project-data"))
    // Deliberate module dependency: library code opens read-only (ADR 0150).
    implementation(project(":modules:library-code"))
    implementation(libs.spring.context)
    // Hover, completion and signature docs arrive as Markdown: commonmark parses it into blocks the popups show as
    // JavaFX text (ADR 0147).
    implementation(libs.commonmark)
    // The completion popup shows an icon per item kind (ADR 0012, ADR 0147).
    implementation(libs.ikonli.javafx)
    implementation(libs.ikonli.materialdesign2)

    // FakeLanguageServers: logic tests drive bindings, banners and restarts over in-process fake language servers.
    testImplementation(testFixtures(project(":modules:language-servers")))
    // LogCapture: a failing diagnostics source is logged without the text it analysed (ADR 0186).
    testImplementation(project(":modules:test-support"))
    // PythonSampleViewer: the sample viewer of the code intelligence tests.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
