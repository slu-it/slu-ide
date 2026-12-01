plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
    // imageZoom and imageWebView: the internal image view's zoom controls and web view, for the zoom tests of previews.
    `java-test-fixtures`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // javafx.web: the image view and the SVG preview are WebViews (ADRs 0016, 0017).
    modules("javafx.controls", "javafx.web")
    configurations = arrayOf("implementation", "testFixturesImplementation")
}

dependencies {
    // Deliberate module API dependency: the viewers are FileViewers on the editor base, and the SVG source side is the
    // public CodeEditors (ADR 0203).
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: the SVG preview is a PreviewFileViewer on the preview base, the image view
    // uses its zoom and page frame, and the PNG exports its rasterizer (ADR 0203).
    api(project(":modules:editors:editor-preview"))
    // Deliberate module dependency: the custom-size PNG export measures and draws off the FX thread on named, logged
    // threads (ADR 0060).
    implementation(project(":modules:background-tasks"))
    // Deliberate module dependency: the SVG source side knows the comment syntax of a file (CommentSyntax).
    implementation(project(":modules:text-editing"))
    // Deliberate module dependency: the image viewer checks an image's size from its header before it renders it, so
    // that a decompression bomb cannot fill the heap (ADR 0175).
    implementation(project(":modules:image-limits"))
    implementation(libs.spring.context)

    // Hand-built image files and bomb headers (TestImages).
    testImplementation(testFixtures(project(":modules:image-limits")))
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The tests read the source's RichTextFX area (sourceArea).
    testImplementation(libs.richtextfx)
    // SourceArea, KeyPresses, MouseEvents and ZoomEvents from the preview base's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-preview")))
}
