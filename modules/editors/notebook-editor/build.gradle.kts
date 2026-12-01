plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
    // NotebookPages: the page of a notebook through the internal renderer, for the ide's real-Markdown tests.
    `java-test-fixtures`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // javafx.web: the notebook preview is a WebView (ADR 0017).
    modules("javafx.controls", "javafx.web")
}

dependencies {
    // Deliberate module API dependency: NotebookFileViewer is a PreviewFileViewer whose source side is the public
    // CodeEditors and whose code cells are highlighted through the SyntaxHighlighters of the core languages (ADR 0203).
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: the notebook is a Preview on the preview base (page frame, zoom, folds), and
    // reaches Markdown only through its MarkdownRendering SPI, which the Markdown preview implements (ADR 0017,
    // ADR 0203).
    api(project(":modules:editors:editor-preview"))
    // Deliberate module dependency: the viewer knows the comment syntax of a file (CommentSyntax).
    implementation(project(":modules:text-editing"))
    implementation(libs.spring.context)
    // The page is built and sanitised with jsoup (ADR 0016).
    implementation(libs.jsoup)
    // Jupyter notebooks are JSON (ADR 0017).
    implementation(libs.jackson.databind)

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The registry of the core languages (syntaxHighlighters) from editor-core's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
}
