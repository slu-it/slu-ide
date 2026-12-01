plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

dependencies {
    // Draws the diagrams in-process: the MIT build, with its stdlib (C4, icons, themes) inside the jar (ADR 0193).
    implementation(libs.plantuml.mit)
    // Deliberate module dependency: Graphviz's dot is looked up through the login shell (loginShellPrints, ADR 0193).
    implementation(project(":modules:login-shell"))

    // LogCapture for the log lines of a failed dot lookup and a failed render.
    testImplementation(project(":modules:test-support"))
}
