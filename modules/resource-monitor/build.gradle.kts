plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

dependencies {
    // The output of the `ps` runs is read on NamedThreads, which logs what a task throws.
    implementation(project(":modules:background-tasks"))
}
