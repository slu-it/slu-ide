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
    // Deliberate module API dependency: the edits of a TextChange are the editor base's OffsetEdits (ADR 0203,
    // ADR 0211).
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: an EditingTarget states its IndentStyle (text-editing).
    api(project(":modules:text-editing"))
}
