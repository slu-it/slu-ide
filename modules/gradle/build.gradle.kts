plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    modules("javafx.controls")
}

dependencies {
    // Deliberate module API dependency: GradleTrustCheck is a ProjectTrustCheck (ADR 0053).
    api(project(":modules:project-trust"))
    // Deliberate module API dependency: GradleSession takes the window's CommandRunSession, and the view runs tasks and
    // loads with a CommandRunner in a RunPane (ADR 0088).
    api(project(":modules:command-runs"))
    // The session's thread is one of NamedThreads (ADR 0060).
    implementation(project(":modules:background-tasks"))
    // Deliberate module dependency: the global gradle check is loginShellFinds.
    implementation(project(":modules:login-shell"))
    // Deliberate module API dependency: the viewers of build files are public SourceFileViewers and NamedFileViewers
    // showing a CodeEditor (ADR 0047).
    api(project(":modules:editors:editor-core"))
    // The task list is JSON written by the init script (ADR 0085).
    implementation(libs.jackson.databind)
    implementation(libs.spring.context)

    // Runs the init script on a fixture build with the Gradle that runs this build (InitScriptTest).
    testImplementation(gradleTestKit())
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    testImplementation(libs.richtextfx)

    // The sample viewers (Kotlin, Groovy) that the tests compare the build files' viewers with, from editor-core's test
    // fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
}
