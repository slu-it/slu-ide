plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // javafx.web: Mermaid draws in a WebView, on the page and offscreen (ADRs 0016, 0017).
    modules("javafx.controls", "javafx.web")
}

dependencies {
    // Deliberate module API dependency: MermaidPreview is a Preview on the preview base (page frame, zoom), the
    // assets are its PageAssets, and the export drawing runs in its offscreen page (ADR 0203).
    api(project(":modules:editors:editor-preview"))
    // Mermaid's export drawing talks JSON with the offscreen page.
    implementation(libs.jackson.databind)
    // The page of a Mermaid diagram is built with jsoup (ADR 0016).
    implementation(libs.jsoup)

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
