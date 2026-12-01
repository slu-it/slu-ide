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
    // Deliberate module API dependency: open() and openConsole() return an EditorTab (ADR 0071).
    api(project(":modules:editors:editor-area"))
    // Deliberate module dependency: the sbx check runs on a logged thread, ADR 0060.
    implementation(project(":modules:background-tasks"))
    // Deliberate module API dependency: sandboxes run in terminal tabs (ADR 0010).
    api(project(":modules:terminal"))
    // Deliberate module dependency: sbx is looked up in the user's login shell (loginShellFinds, ADR 0087).
    implementation(project(":modules:login-shell"))
    implementation(libs.spring.context)

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
