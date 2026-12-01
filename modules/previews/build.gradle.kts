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
    // Deliberate module dependency: exports and image downloads run on logged threads and as window tasks,
    // ADRs 0060, 0061.
    implementation(project(":modules:background-tasks"))
    // Deliberate module dependency: the workflow viewer draws GitHub Actions workflows with WorkflowGraphs, fed by
    // the bundled parser it runs (ADR 0075).
    implementation(project(":modules:github-actions"))
    // Deliberate module dependency: the source side of a preview knows the comment syntax of a file (CommentSyntax).
    implementation(project(":modules:text-editing"))
    // Deliberate module dependency: the image viewer checks an image's size from its header before it renders it, so
    // that a decompression bomb cannot fill the heap (ADR 0175).
    implementation(project(":modules:image-limits"))
    // Deliberate module dependency: the PlantUML preview, the Markdown and notebook fences and the exports draw with
    // the engine's PlantUml.render (ADR 0193); both are in the editor family.
    implementation(project(":modules:plantuml"))
    implementation(libs.spring.context)
    // Markdown preview: commonmark renders HTML, jsoup sanitises it (ADR 0016).
    implementation(libs.bundles.commonmark)
    implementation(libs.jsoup)
    // Jupyter notebooks are JSON (ADR 0017).
    implementation(libs.jackson.databind)
    // The YAML preview reads SnakeYAML's event stream only, never constructing types (ADR 0079). No version here: the
    // Spring Boot BOM manages it.
    implementation(libs.snakeyaml)
    // Toolbar icons: Material Design Icons, like the file explorer's (ADR 0012).
    implementation(libs.ikonli.javafx)
    implementation(libs.ikonli.materialdesign2)

    // Hand-built image files and bomb headers (TestImages).
    testImplementation(testFixtures(project(":modules:image-limits")))
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The tests read the source's RichTextFX area (SourceArea.kt).
    testImplementation(libs.richtextfx)

    // The registry of the core languages (syntaxHighlighters) from editor-core's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
    // SourceArea, KeyPresses, MouseEvents, ZoomEvents and FakeFenceRenderer from the preview base's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-preview")))
}
