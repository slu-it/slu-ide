plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // The window's charts and process table (`javafx.scene.chart` is part of the controls module).
    modules("javafx.controls")
}

dependencies {
    // ResourceMonitor is a Spring bean, which owns the always-on recorder.
    implementation(libs.spring.context)
    // The recorder samples on a NamedThreads thread and the output of the `ps` runs is read on one; NamedThreads logs
    // what a task throws.
    implementation(project(":modules:background-tasks"))
    // The process table names a child process by the label its owner registered (a terminal tab's name, a run's
    // title), looked up by pid and start instant (ADR 0202).
    implementation(project(":modules:child-processes"))

    // LogCapture for the recorder's and the stopper's log lines.
    testImplementation(project(":modules:test-support"))
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
