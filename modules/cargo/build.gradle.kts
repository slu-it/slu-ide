plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

dependencies {
    // Reads the crates.io index's JSON lines. No version here: the Spring Boot BOM manages it.
    implementation(libs.jackson.databind)
}
