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
    // Deliberate module API dependency: the viewer is a CodeFileViewer and the highlighter a SyntaxHighlighter on the
    // editor base (ADR 0203).
    api(project(":modules:editors:editor-core"))
    // Deliberate module dependency: the viewer states its comment syntax (text-editing).
    implementation(project(":modules:text-editing"))
    implementation(libs.spring.context)

    // Highlighted and the rest of editor-core's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
}
