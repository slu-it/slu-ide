plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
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
}
