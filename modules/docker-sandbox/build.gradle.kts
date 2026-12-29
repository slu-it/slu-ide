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
    // Deliberate module API dependency: the sbx check runs on a logged thread (ADR 0060), and AskClaude's constructor
    // takes the window's BackgroundTasks for the rows of waiting prompts.
    api(project(":modules:background-tasks"))
    // Deliberate module API dependency: Ask Claude extends the code editors (CodeEditorExtension, ADR 0108).
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: sandboxes run in terminal tabs (ADR 0010).
    api(project(":modules:terminal"))
    // Deliberate module dependency: sbx is looked up in the user's login shell (loginShellFinds, ADR 0087).
    implementation(project(":modules:login-shell"))
    implementation(libs.spring.context)
    // SnakeYAML reads an Environment session's sbxenv.yaml for its agent and command (ADR 0220).
    implementation(libs.snakeyaml)

    // Test-only module dependency: LogCapture for what sessions, their setup and reading sbxenv.yaml log (ADR 0186).
    testImplementation(project(":modules:test-support"))
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
