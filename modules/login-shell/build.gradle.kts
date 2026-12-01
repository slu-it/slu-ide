plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

dependencies {
    // The login shell runs in a pseudo terminal of its own, so that interactive startup files behave as in a terminal
    // tab (ADR 0087).
    implementation(libs.pty4j)
}
