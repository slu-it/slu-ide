plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    modules("javafx.graphics")
}

// The image on the system clipboard as raw pixels and as PNG, and the names of pasted files (ADR 0167, 0188, 0206): a
// plain library without Spring beans, so that the explorer and the Markdown editor paste the same way. ImageIO comes
// from the JDK; no module dependencies.

dependencies {
    // The clipboard needs the JavaFX toolkit, which TestFX starts.
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
