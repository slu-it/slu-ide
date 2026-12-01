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
    // Deliberate module dependency: exports and image downloads run on logged threads and as window tasks,
    // ADRs 0060, 0061.
    implementation(project(":modules:background-tasks"))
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

    // Test-only dependency: the Markdown tests read Mermaid's assets (MermaidAssets; ADR 0203).
    testImplementation(project(":modules:editors:mermaid-rendering"))
    // Test-only dependency: the tests build the registry of all file-viewers languages (TestHighlighters).
    testImplementation(project(":modules:file-viewers"))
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
    // Test-only dependency: the Mermaid viewer is the sample of the zoom keys test (ZoomUiTest), with Mermaid's
    // highlighter in its own registry (the same transition edge).
    testImplementation(project(":modules:editors:mermaid-editor"))
    // SourceArea, KeyPresses, MouseEvents, ZoomEvents and FakeFenceRenderer from the preview base's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-preview")))
}
