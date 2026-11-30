plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

dependencies {
    // The recorder samples on a NamedThreads thread and the output of the `ps` runs is read on one; NamedThreads logs
    // what a task throws.
    implementation(project(":modules:background-tasks"))

    // LogCapture for the recorder's log lines.
    testImplementation(project(":modules:test-support"))
}
