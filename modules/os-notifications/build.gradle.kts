plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

// Thoreau's own OS notifications (ADR 0221): a foundation module without JavaFX.
dependencies {
    // OsNotifications is a singleton found by component scan.
    implementation(libs.spring.context)
    // The macOS backend calls UserNotifications through the Objective-C runtime via JNA (ADR 0221); the same version
    // pty4j brings.
    implementation(libs.jna)

    // The notifications are set up and posted on a logged NamedThreads thread (ADR 0060).
    implementation(project(":modules:background-tasks"))

    // LogCapture for the warnings, which never carry a notification's texts.
    testImplementation(project(":modules:test-support"))
}
