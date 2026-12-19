plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars. The run's state is
    // made of JavaFX properties and lists, and the questions before a run are Alerts.
    version = libs.versions.javafx.get()
    modules("javafx.controls")
}

dependencies {
    // Deliberate module API dependency: TestRuns' public constructor takes the window's BackgroundTasks, which show a
    // row while tests run (ADR 0061, ADR 0217).
    api(project(":modules:background-tasks"))
    // Deliberate module dependency: test commands run in the user's interactive login shell (loginShellRunning,
    // ADR 0087, ADR 0217).
    implementation(project(":modules:login-shell"))
    // The test command runs in a pseudo terminal of its own, as login-shell runs its shell (ADR 0087, ADR 0217).
    implementation(libs.pty4j)
    // Deliberate module dependency: the Resource Monitor names the test run's shell "Tests" (ADR 0202).
    implementation(project(":modules:child-processes"))
    // TestRuns is a Spring @Component of the window scope.
    implementation(libs.spring.context)

    // TestRunDialogsUiTest shows the questions and runs the window's defaults.
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
