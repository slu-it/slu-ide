plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    modules("javafx.controls")
}

dependencies {
    // Deliberate module API dependency: the editor asks the file viewers for the view of a file.
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: open files are watched for changes on disk (ADR 0006).
    api(project(":modules:file-watcher"))
    // Deliberate module API dependency: file views use the editor font from the settings (ADR 0008).
    api(project(":modules:settings"))
    implementation(libs.spring.context)
    implementation(libs.ikonli.javafx)
    implementation(libs.ikonli.materialdesign2)

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The UI tests open files in real previews.
    // FenceRenderers (the fence registry the preview viewers are built with) come from the preview base.
    testImplementation(project(":modules:editors:editor-preview"))
    // PreviewOnlyViewer (opens in its preview alone), ZoomingPreviewViewer (a zooming preview) and
    // SourceFirstZoomingViewer (a zooming preview that opens as source): the samples of the focus tests.
    testImplementation(testFixtures(project(":modules:editors:editor-preview")))
    testImplementation(project(":modules:previews"))
    // Diff views are RichTextFX code areas; the tests read their text.
    testImplementation(libs.richtextfx)

    // Test-only dependency: the tests open files in the env viewer and build the registry of all languages.
    testImplementation(project(":modules:file-viewers"))
    // The registry of the core languages (syntaxHighlighters) from editor-core's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
}
