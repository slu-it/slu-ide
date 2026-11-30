plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

// Labels the app's child processes by pid and start instant for the Resource Monitor: a plain library without Spring,
// JavaFX or third-party libraries, so that any module that starts a process can name it. No dependencies.
