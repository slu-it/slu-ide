plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
    // SourceArea, KeyPresses, MouseEvents, ZoomEvents and the fixture viewers (PreviewOnlyViewer, ZoomingPreviewViewer,
    // SourceFirstZoomingViewer, SplitPreviewViewer): tests of the type modules' previews and of other modules.
    `java-test-fixtures`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // javafx.web: the previews are WebViews (ADRs 0016, 0017).
    modules("javafx.controls", "javafx.web")
    // The test fixtures build key, mouse and zoom events and read the source area, so they compile against the same
    // platform jars.
    configurations = arrayOf("implementation", "testFixturesImplementation")
}

dependencies {
    // Deliberate module API dependency: the previews are FileViewers whose source side is the public CodeEditors and
    // whose highlighting comes from the SyntaxHighlighters; the zoom steps, keys and stylesheet are shared from its
    // zoom package (ADR 0083).
    api(project(":modules:editors:editor-core"))
    // Deliberate module dependency: exports run on logged threads and as window tasks, ADRs 0060, 0061.
    implementation(project(":modules:background-tasks"))
    // Deliberate module dependency: the source side of a preview knows the comment syntax of a file (CommentSyntax).
    implementation(project(":modules:text-editing"))
    // Deliberate module dependency: the live preview switch is kept in the shared data file; LivePreview takes the
    // ProjectDataStore (ADR 0101, ADR 0209).
    implementation(project(":modules:project-data"))
    implementation(libs.spring.context)
    // Deliberate API dependency: the page frame and the sanitising of preview HTML are built with jsoup (ADR 0016), and
    // FenceSession and the Preview API take its Elements.
    api(libs.jsoup)
    // The fold state of a preview is kept as JSON.
    implementation(libs.jackson.databind)
    // Toolbar icons: Material Design Icons, like the file explorer's (ADR 0012).
    implementation(libs.ikonli.javafx)
    implementation(libs.ikonli.materialdesign2)

    testFixturesImplementation(libs.testfx.core)
    // SourceArea reads the source's RichTextFX area.
    testFixturesImplementation(libs.richtextfx)

    // Generic test helpers: LogCapture for the warning of a switch that cannot be saved (ADR 0186).
    testImplementation(project(":modules:test-support"))
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    testImplementation(libs.richtextfx)
    // The registry of the core languages (syntaxHighlighters) from editor-core's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
}
