plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // javafx.web: the previews are WebViews (ADRs 0016, 0017).
    modules("javafx.controls", "javafx.web")
}

dependencies {
    // Deliberate module API dependency: the viewer is a FileViewer whose source side is the public CodeEditors and
    // whose highlighting comes from the core Highlighters (ADR 0203).
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: the PEM preview is a PreviewFileViewer on the preview base (page frame, zoom;
    // ADR 0203).
    api(project(":modules:editors:editor-preview"))
    // Deliberate module dependency: the source side of a preview knows the comment syntax of a file (CommentSyntax).
    implementation(project(":modules:text-editing"))
    implementation(libs.spring.context)
    // The certificate fields come from files, so the preview escapes them with jsoup's Entities (ADR 0016).
    implementation(libs.jsoup)

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The tests read the source's RichTextFX area (SourceArea).
    testImplementation(libs.richtextfx)
    // The registry of the core languages (syntaxHighlighters) from editor-core's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
    // SourceArea, KeyPresses and MouseEvents from the preview base's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-preview")))
}
