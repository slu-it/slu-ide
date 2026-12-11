plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // javafx.web: the preview is a WebView (ADR 0016); the engine runs its ready callbacks on the FX thread
    // (Platform.runLater).
    modules("javafx.controls", "javafx.web")
}

dependencies {
    // Deliberate module API dependency: AsciidocFileViewer is a viewer on the editor base, the source side of the
    // preview is the public CodeEditors, and listings are highlighted through the SyntaxHighlighters; the highlighter is
    // a SyntaxHighlighter and finds the languages of its source blocks in that registry (ADR 0031, 0203).
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: the AsciiDoc preview is a Preview on the preview base (page frame, fences),
    // and AsciidocFileViewer a PreviewFileViewer (ADR 0203).
    api(project(":modules:editors:editor-preview"))
    // Deliberate module API dependency: AsciidocEditingContribution is an IntelligenceContribution (a public bean type)
    // that registers the format, completion and diagnostics sources, and the engine's problems carry the editors'
    // SourceSeverity (ADR 0145, 0210, 0212).
    api(project(":modules:editors:editor-intelligence"))
    // Deliberate module dependency: the preview renders again when a file its document includes changes on disk; the
    // viewer hands it the app's FileWatcher (ADR 0006, ADR 0210).
    implementation(project(":modules:file-watcher"))
    // Deliberate module dependency: the syntax-neutral editing helpers (edit targets and changes, document lines, the
    // Windows key rule, the format toolbar and menu plumbing, the shared key combinations) are the editors library
    // markup-editing's, shared with the other markup formats (ADR 0211, 0212). Not api: no public signature of this
    // module has its types.
    implementation(project(":modules:editors:markup-editing"))
    // Deliberate module dependency: the viewer states its comment syntax, and the word count takes what a word is from
    // WordRules (text-editing, ADR 0213).
    implementation(project(":modules:text-editing"))
    // Deliberate module dependency: the image features of the editors scan the project and save pasted images as
    // tasks of the window's BackgroundTasks, on logged NamedThreads, as does the link completion's virtual thread
    // (ADR 0060, 0061, 0211, 0212).
    implementation(project(":modules:background-tasks"))
    // Deliberate module dependency: the contribution hands the window's project data to the image features, which
    // remember the folder of the last pasted image per project (ADR 0090, 0211).
    implementation(project(":modules:project-data"))
    implementation(libs.spring.context)
    // The icons of the formatting buttons (ADR 0207, 0212).
    implementation(libs.ikonli.javafx)
    implementation(libs.ikonli.materialdesign2)
    // Converts AsciiDoc in-process: Asciidoctor on JRuby (ADR 0210).
    implementation(libs.asciidoctorj)
    // The engine's post-pass turns the source-line roles into data-line attributes (ADR 0210); the preview replaces
    // the diagram blocks and highlights the listings of the converted page.
    implementation(libs.jsoup)

    // The UI tests run the app's engine with the real FX thread, and the preview in a real web view.
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The tests scroll the source's RichTextFX area (SourceArea).
    testImplementation(libs.richtextfx)
    // Highlighted, assertFast and the registry builder of editor-core's test fixtures (syntaxHighlighters, also for the
    // highlighted listings of the preview).
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
    // The marked-text notation (parseMarked, checkChange) and the RecordingEditor of the editing tests.
    testImplementation(testFixtures(project(":modules:editors:markup-editing")))
    // FakeFenceRenderer and the rest of the preview base's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-preview")))
}
