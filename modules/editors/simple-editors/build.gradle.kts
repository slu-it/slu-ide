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
    // Deliberate module dependency: the viewers are CodeFileViewers on the editor base (ADR 0203). An api dependency:
    // the viewers' signatures have the base's types.
    api(project(":modules:editors:editor-core"))
    implementation(libs.spring.context)
    // Deliberate module dependency: viewers state their comment syntax and indent style (text-editing). An api
    // dependency: ExtensibleCodeEditor's positions are text-editing's TextPosition (ADR 0141).
    api(project(":modules:text-editing"))

    // assertFast and lines (EnvPerformanceTest), CodeViewDriver, codeView, openCodeView and press (the UI tests).
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
    testImplementation(libs.richtextfx)
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
