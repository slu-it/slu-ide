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
    // Deliberate module dependency: the language viewers are CodeFileViewers, their highlighters SyntaxHighlighters
    // (ADR 0203). An api dependency: the viewers' signatures have the base's types, and the modules that show files
    // take the editors from here.
    api(project(":modules:editors:editor-core"))
    implementation(libs.spring.context)
    // Deliberate module dependency: viewers state their comment syntax and indent style (text-editing). An api
    // dependency: ExtensibleCodeEditor's positions are text-editing's TextPosition (ADR 0141).
    api(project(":modules:text-editing"))
    // Language highlighters: RSyntaxTextArea only provides its lexers (ADR 0005).
    implementation(libs.rsyntaxtextarea)

    // Highlighted, the registry of the core languages and CodeViewDriver, press (the highlighting and viewer tests).
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
    testImplementation(libs.richtextfx)
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
