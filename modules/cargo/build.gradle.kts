plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // ProjectTrust (the session's constructor takes it) keeps its state in a JavaFX property: javafx.base, no UI.
    version = libs.versions.javafx.get()
    modules("javafx.base")
}

dependencies {
    // Deliberate module API dependency: CargoSession's public constructor takes the window's ProjectTrust (ADR 0053).
    api(project(":modules:project-trust"))
    // Deliberate module API dependency: CargoSession's public constructor takes the window's CargoToolchains, and its
    // views ask CargoCoverage and CargoRoots.
    api(project(":modules:rust-common"))
    // CargoCommands quotes every word with ShellWords (ADR 0088).
    implementation(project(":modules:command-runs"))
    // The session's thread is one of NamedThreads (ADR 0060).
    implementation(project(":modules:background-tasks"))
    // Reads the crates.io index's JSON lines and `cargo metadata`'s output. No version here: the Spring Boot BOM manages it.
    implementation(libs.jackson.databind)
    implementation(libs.spring.context)

    // CargoSessionSpringTest builds the session as Spring does, over a real ProjectTrust (TrustedProjects, a SettingsStore).
    testImplementation(project(":modules:settings"))
    // LogCapture (ADR 0186).
    testImplementation(project(":modules:test-support"))
}
