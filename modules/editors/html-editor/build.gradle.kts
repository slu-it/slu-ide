plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // javafx.web: the HTML preview is a WebView (ADRs 0016, 0017).
    modules("javafx.controls", "javafx.web")
}

dependencies {
    // Deliberate module API dependency: the viewer is a PreviewFileViewer whose source side is the public CodeEditors
    // and whose highlighting comes from CoreHighlighters (ADR 0203).
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: the viewer is a PreviewFileViewer on the preview base (page frame, links,
    // zoom; ADR 0203).
    api(project(":modules:editors:editor-preview"))
    // Deliberate module dependency: the source side knows the comment syntax of a file (CommentSyntax).
    implementation(project(":modules:text-editing"))
    implementation(libs.spring.context)

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The tests read the source's RichTextFX area (sourceArea).
    testImplementation(libs.richtextfx)
    // The registry of the core languages (syntaxHighlighters) from editor-core's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
    // SourceArea, KeyPresses, MouseEvents and ZoomEvents from the preview base's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-preview")))
}
