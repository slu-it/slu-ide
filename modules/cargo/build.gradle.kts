plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

dependencies {
    // CargoCommands quotes every word with ShellWords (ADR 0088).
    implementation(project(":modules:command-runs"))
    // Reads the crates.io index's JSON lines and `cargo metadata`'s output. No version here: the Spring Boot BOM manages it.
    implementation(libs.jackson.databind)
}
