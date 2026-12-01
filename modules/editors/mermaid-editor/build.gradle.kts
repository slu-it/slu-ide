plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // javafx.web: the Mermaid preview is a WebView (ADRs 0016, 0017).
    modules("javafx.controls", "javafx.web")
}

dependencies {
    // Deliberate module API dependency: the viewer is a PreviewFileViewer on the preview base and the highlighter a
    // SyntaxHighlighter on the editor base; the fence renderer is the preview base's FenceRenderer (ADR 0203).
    api(project(":modules:editors:editor-core"))
    api(project(":modules:editors:editor-preview"))
    // Deliberate module dependency: the viewer's page is MermaidPreview and the fences load MermaidAssets and draw an
    // export with the DiagramDrawer (ADR 0203).
    implementation(project(":modules:editors:mermaid-rendering"))
    // Deliberate module dependency: the viewer states its comment syntax (text-editing).
    implementation(project(":modules:text-editing"))
    implementation(libs.spring.context)
    // The placeholder of a fence and the drawings of an export are jsoup elements (ADR 0016).
    implementation(libs.jsoup)
    // The highlighter's line rules run on RSyntaxTextArea's token types.
    implementation(libs.rsyntaxtextarea)

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The tests read the source's RichTextFX area (SourceArea).
    testImplementation(libs.richtextfx)
    // Highlighted, assertFast and the registry of the core languages (syntaxHighlighters).
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
    // SourceArea and the rest of the preview base's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-preview")))
}
