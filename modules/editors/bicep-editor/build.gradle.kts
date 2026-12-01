plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // javafx.web: the resource graph preview is a WebView (ADRs 0016, 0017).
    modules("javafx.controls", "javafx.web")
}

dependencies {
    // Deliberate module API dependency: the viewers are CodeFileViewers and the highlighter a SyntaxHighlighter on the
    // editor base (ADR 0203).
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: BicepFileViewer is a PreviewFileViewer on the preview base (page frame, zoom,
    // modes; ADR 0203).
    api(project(":modules:editors:editor-preview"))
    // Deliberate module dependency: the graph page is MermaidPreview.render (ADR 0203).
    implementation(project(":modules:editors:mermaid-rendering"))
    // Deliberate module dependency: the viewers state their comment syntax (text-editing).
    implementation(project(":modules:text-editing"))
    implementation(libs.spring.context)
    // The page frame and the note of the preview are jsoup elements (ADR 0016).
    implementation(libs.jsoup)

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The tests read the source's RichTextFX area (SourceArea).
    testImplementation(libs.richtextfx)
    // Highlighted, assertFast and the registry of the core languages (syntaxHighlighters).
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
    // SourceArea and the rest of the preview base's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-preview")))
}
