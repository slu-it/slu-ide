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
    // Tools take and give Jackson 3 trees (`JsonNode` arguments, `ObjectNode` input schemas), so `api`. No version here:
    // the Spring Boot BOM, which the root build applies to every module, manages it.
    api(libs.jackson.databind)
    // Deliberate module API dependency: `ThoreauMcp` reads and stores the port and the switch in the project data, and
    // its constructor takes the `ProjectDataStore` (ADR 0220).
    api(project(":modules:project-data"))
    // Deliberate module API dependency: `McpProjectSettingsPage` is a `ProjectSettingsPage` (ADR 0220).
    api(project(":modules:settings"))
    // Deliberate module API dependency: `ThoreauMcp` keeps the `EditorTab` of each session (ADR 0220).
    api(project(":modules:editors:editor-area"))
    implementation(libs.spring.context)

    // Generic test helpers: LogCapture (ADR 0186), for what the server logs and what it must never log.
    testImplementation(project(":modules:test-support"))
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
