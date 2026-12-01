plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // javafx.web: the workflow preview and the bundled parser are WebViews (ADRs 0017, 0075).
    modules("javafx.controls", "javafx.web")
}

dependencies {
    // Deliberate module API dependency: the viewer is a PathFileViewer on the editor base and its source side is the
    // public highlighter of CoreHighlighters (ADR 0203).
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: the viewer is a PreviewFileViewer on the preview base (page frame, zoom,
    // exports; ADR 0203).
    api(project(":modules:editors:editor-preview"))
    // Deliberate module dependency: the workflow graph is drawn by MermaidPreview.render (ADR 0203).
    implementation(project(":modules:editors:mermaid-rendering"))
    // Deliberate module dependency: the preview parses and fetches references on logged threads and as window tasks,
    // ADRs 0060, 0061.
    implementation(project(":modules:background-tasks"))
    // Deliberate module dependency: the viewer draws workflows with WorkflowGraphs, fed by the bundled parser it runs
    // (WorkflowParser), and takes the window's RemoteSources as a window service (ADR 0075, 0076).
    implementation(project(":modules:github-actions"))
    // Deliberate module dependency: the viewer states its comment syntax (text-editing).
    implementation(project(":modules:text-editing"))
    implementation(libs.spring.context)
    // The page frame and the notes are jsoup elements (ADR 0016).
    implementation(libs.jsoup)

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The tests read the source's RichTextFX area (SourceArea).
    testImplementation(libs.richtextfx)
    // The parser test reads the parser's JSON as a JsonNode tree (ADR 0075).
    testImplementation(libs.jackson.databind)
    // SourceArea and the rest of the preview base's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-preview")))
}
