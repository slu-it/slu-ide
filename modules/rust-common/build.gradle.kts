plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

dependencies {
    // Deliberate module API dependency: CargoTrustCheck is a ProjectTrustCheck (ADR 0053).
    api(project(":modules:project-trust"))
    // Deliberate module dependency: cargo is found through the user's login shell (loginShellPrints, ADR 0087).
    implementation(project(":modules:login-shell"))
    // Deliberate module dependency: CargoSettings keeps the cargo path in the SettingsStore.
    implementation(project(":modules:settings"))
    // The classes are Spring @Components.
    implementation(libs.spring.context)

    // LogCapture (ADR 0186).
    testImplementation(project(":modules:test-support"))
}
