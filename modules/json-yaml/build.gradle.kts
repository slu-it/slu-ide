plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

// JSON and YAML analysis with offsets for the editors (round 1: the checks behind the live diagnostics): a plain
// library without Spring and without JavaFX, so that any module can use it. JSON needs no dependencies (own scanner
// and parser); YAML reads SnakeYAML's events.

dependencies {
    // The YAML checks read SnakeYAML's event stream only, never constructing types, so aliases are never expanded and
    // tags never load classes (ADR 0079, as the YAML preview). No version here: the Spring Boot BOM manages it.
    implementation(libs.snakeyaml)
}
