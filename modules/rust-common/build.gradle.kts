plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
    // toolchainsWithoutCargo: other modules' tests build CargoToolchains that find no cargo on any machine.
    `java-test-fixtures`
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

    // The test fixtures name CargoToolchains, a Spring bean, and CargoSettings.
    testFixturesImplementation(platform(libs.spring.boot.dependencies))
    testFixturesImplementation(libs.spring.context)
    testFixturesImplementation(project(":modules:settings"))

    // LogCapture (ADR 0186).
    testImplementation(project(":modules:test-support"))
}
