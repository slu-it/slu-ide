plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // javafx.graphics: the engine runs its ready callbacks on the FX thread (Platform.runLater).
    modules("javafx.graphics")
}

dependencies {
    // Deliberate module dependency: the engine's problems carry the editors' SourceSeverity, which the AsciiDoc
    // diagnostics hand on unchanged (ADR 0210).
    implementation(project(":modules:editors:editor-intelligence"))
    implementation(libs.spring.context)
    // Converts AsciiDoc in-process: Asciidoctor on JRuby (ADR 0210).
    implementation(libs.asciidoctorj)
    // The engine's post-pass turns the source-line roles into data-line attributes (ADR 0210).
    implementation(libs.jsoup)

    // The UI test runs the app's engine with the real FX thread.
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
