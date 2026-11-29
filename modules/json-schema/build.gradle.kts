plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

// JSON Schema for the JSON and YAML editors (round 4): the bundled schemas, the SchemaStore catalog, the matcher and
// the cache with the one explicit download. A plain library without Spring and without JavaFX, so that any module can
// use it (ADR 0200).

dependencies {
    // Validation, completion and hover read json-yaml's value tree and completion places (same family).
    implementation(project(":modules:json-yaml"))
    // Reads the manifest, the catalog and the cache index (Jackson 3, version from the Spring Boot BOM).
    implementation(libs.jackson.databind)
    // The validator that the validation of a later package runs through; remote fetching stays off, schemas are read
    // through SchemaTexts (bundle and cache only).
    implementation(libs.json.schema.validator)
}
