plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

dependencies {
    // Tools take and give Jackson 3 trees (`JsonNode` arguments, `ObjectNode` input schemas), so `api`. No version here:
    // the Spring Boot BOM, which the root build applies to every module, manages it.
    api(libs.jackson.databind)

    // Generic test helpers: LogCapture (ADR 0186), for what the server logs and what it must never log.
    testImplementation(project(":modules:test-support"))
}
