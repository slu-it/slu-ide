plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // javafx.web: the previews and the image view are WebViews (ADRs 0016, 0017).
    modules("javafx.controls", "javafx.web")
}

dependencies {
    // Deliberate module API dependency: the previews are FileViewers whose source side is the public CodeEditors and
    // whose highlighting comes from Highlighters (ADR 0069); the zoom steps, keys and stylesheet are shared
    // from its zoom package (ADR 0083).
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: every preview is a PreviewFileViewer on the preview base (page frame, fences,
    // zoom, folds, exports; ADR 0203).
    api(project(":modules:editors:editor-preview"))
    // Deliberate module dependency: the Bicep preview draws the resource graph that file-viewers builds
    // (BicepResourceGraph).
    implementation(project(":modules:file-viewers"))
    // Deliberate module dependency: the Bicep and workflow previews draw their generated graphs with
    // MermaidPreview.render, and the Markdown tests read its assets (MermaidAssets; ADR 0203).
    implementation(project(":modules:editors:mermaid-rendering"))
    // Deliberate module dependency: exports and image downloads run on logged threads and as window tasks,
    // ADRs 0060, 0061.
    implementation(project(":modules:background-tasks"))
    // Deliberate module dependency: the workflow viewer draws GitHub Actions workflows with WorkflowGraphs, fed by
    // the bundled parser it runs (ADR 0075).
    implementation(project(":modules:github-actions"))
    // Deliberate module dependency: the source side of a preview knows the comment syntax of a file (CommentSyntax).
    implementation(project(":modules:text-editing"))
    implementation(libs.spring.context)
    // Markdown preview: commonmark renders HTML, jsoup sanitises it (ADR 0016).
    implementation(libs.bundles.commonmark)
    implementation(libs.jsoup)
    // Jupyter notebooks are JSON (ADR 0017).
    implementation(libs.jackson.databind)
    // Toolbar icons: Material Design Icons, like the file explorer's (ADR 0012).
    implementation(libs.ikonli.javafx)
    implementation(libs.ikonli.materialdesign2)

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The tests read the source's RichTextFX area (SourceArea.kt).
    testImplementation(libs.richtextfx)

    // The registry of the core languages (syntaxHighlighters) from editor-core's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
    // Test-only dependency: the JSON and YAML viewers are the samples of the preview zoom and context menu tests.
    testImplementation(project(":modules:editors:json-yaml-editor"))
    // Test-only dependency: the image, SVG and HTML viewers are samples of the zoom, export and view tests (the same
    // transition edge; they go when those tests move to editor-preview).
    testImplementation(project(":modules:editors:image-editor"))
    // imageZoom and imageWebView: the zoom tests reach the image view's zoom controls and web view through them.
    testImplementation(testFixtures(project(":modules:editors:image-editor")))
    testImplementation(project(":modules:editors:html-editor"))
    // Test-only dependency: the Mermaid viewer is the sample of the zoom keys test (ZoomUiTest) and of the workflow
    // test that opens the exported graph (WorkflowPreviewUiTest), with Mermaid's highlighter in their own registry
    // (the same transition edge).
    testImplementation(project(":modules:editors:mermaid-editor"))
    // SourceArea, KeyPresses, MouseEvents, ZoomEvents and FakeFenceRenderer from the preview base's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-preview")))
}
