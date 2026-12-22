plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
    // pythonTestsWritingTo: a window test's PythonTests with a runner folder of its own.
    `java-test-fixtures`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars. The launches answer on
    // the JavaFX thread, and TestRuns' API has JavaFX properties (ADR 0218).
    version = libs.versions.javafx.get()
    modules("javafx.controls")
}

dependencies {
    // Deliberate module API dependency: a launch carries a TestRunRequest, whose parser reads runner.py's report
    // (ADR 0217, 0218).
    api(project(":modules:test-runs"))
    // Deliberate module dependency: a test's project, virtual environment and file kind are python-common's.
    implementation(project(":modules:python-common"))
    // The ▶ column (test-runs' RunGutter) and the context menu items are added to an ExtensibleCodeEditor by a
    // CodeEditorExtension.
    implementation(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: PythonTestsContribution is a public IntelligenceContribution (ADR 0145, 0218).
    api(project(":modules:editors:editor-intelligence"))
    // Every word of a run's command line is quoted by ShellWords.quote.
    implementation(project(":modules:command-runs"))
    // Files in virtual environments and libraries offer no runs (LibraryCode).
    implementation(project(":modules:library-code"))
    // The lookups run on a NamedThreads executor.
    implementation(project(":modules:background-tasks"))
    // TestRunReplay: the parser's tests run their recordings through the real engine. testRunsWithoutToolkit: the whole
    // path's test runs a real TestRuns.
    testImplementation(testFixtures(project(":modules:test-runs")))
    // Reads pytest's TOML config files (the tree of pyproject.toml, pytest.toml) and the JSON lines of runner.py.
    implementation(libs.jackson.databind)
    implementation(libs.jackson.dataformat.toml)
    // PythonTests is a Spring @Component of the window scope.
    implementation(libs.spring.context)

    // The Spring BOM gives the fixtures' compile class path the versions of what python-tests' API brings along.
    testFixturesImplementation(platform(libs.spring.boot.dependencies))

    // LogCapture for the warnings of a failing project lookup or scan (ADR 0186).
    testImplementation(project(":modules:test-support"))

    // PythonTestsContributionUiTest builds a window's CodeIntelligence over FakeLanguageServers without any server.
    testImplementation(testFixtures(project(":modules:language-servers")))
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}

tasks.test {
    // RunnerScriptRealPytestTest and PythonRunRealPytestTest run only with SLUIDE_TEST_PYTEST (a python with pytest): a
    // set variable means "check the runs with this one now", so the task is never up to date then (a cached run would
    // keep the skipped test).
    inputs.property("sluideTestPytest", providers.environmentVariable("SLUIDE_TEST_PYTEST").orElse(""))
    outputs.upToDateWhen { System.getenv("SLUIDE_TEST_PYTEST") == null }
}
