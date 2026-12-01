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
    // Deliberate module API dependency: terminals are shown as editor tabs (EditorTab).
    api(project(":modules:editors:editor-area"))
    // Deliberate module API dependency: terminals use the terminal font, store their scroll settings with
    // SettingsStore and add a SettingsPage (ADR 0008, 0067).
    api(project(":modules:settings"))
    // Deliberate module dependency: the shell of every terminal is labelled for the Resource Monitor (tab name or run
    // title, and the folder's name). ChildProcessLabel appears in no public signature, so no api.
    implementation(project(":modules:child-processes"))
    // Deliberate module dependency: the shell command lines of terminals (loginShellRunning, userShell) are the login
    // shell module's, which also looks programs up in that shell (ADR 0087).
    implementation(project(":modules:login-shell"))
    implementation(libs.spring.context)
    implementation(libs.pty4j)
    implementation(libs.jediterm.core)

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
