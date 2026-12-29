plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

dependencies {
    // Tools take and give Jackson 3 trees (`JsonNode` arguments, `ObjectNode` input schemas), so `api`. No version here:
    // the Spring Boot BOM, which the root build applies to every module, manages it.
    api(libs.jackson.databind)
    // Deliberate module API dependency: the port and the switch of a project are stored in the
    // project data (ADR 0220).
    api(project(":modules:project-data"))

    // Generic test helpers: LogCapture (ADR 0186), for what the server logs and what it must never log.
    testImplementation(project(":modules:test-support"))
}
