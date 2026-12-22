plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
    // TestRunReplay: other modules' parser tests drive a TestRunState as TestRuns does.
    `java-test-fixtures`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars. The run's state is
    // made of JavaFX properties and lists, and the questions before a run are Alerts.
    version = libs.versions.javafx.get()
    modules("javafx.controls")
    // The test fixtures read the run's state, which is made of JavaFX properties and lists.
    configurations = arrayOf("implementation", "testFixturesImplementation")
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
    // Deliberate module API dependency: TestRuns.createTab returns the Tests tab as an EditorTab, which the window opens
    // in its editor area (ADR 0217).
    api(project(":modules:editors:editor-area"))
    // Deliberate module API dependency: RunGutter's public constructor takes the ExtensibleCodeEditor it adds its ▶
    // column to (ADR 0217). The Tests tab's toolbar is a WrappingToolbar of groups with a status of fixed width
    // (ADR 0135, ADR 0207).
    api(project(":modules:editors:editor-core"))
    // The Tests tab's output is a read-only RichTextFX area: virtualized, selectable, with styled links (ADR 0217).
    implementation(libs.richtextfx)
    implementation(libs.ikonli.javafx)
    implementation(libs.ikonli.materialdesign2)

    // TestRunDialogsUiTest shows the questions and runs the window's defaults; the Tests tab's UI tests.
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The toolbar probes (groupNodes, drawnText) of the Tests tab's UI tests.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
    // LogCapture for the warning of a report folder that cannot be deleted (ADR 0186).
    testImplementation(project(":modules:test-support"))
}
