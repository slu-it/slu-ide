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
    // The game bean implements Game, the Games menu's extension point (ADR 0208).
    // Deliberate module API dependency: the game bean takes the shared GameZoomPreferences and uses the shared clock,
    // session and views (ADR 0208).
    api(project(":modules:games:game-core"))
    // Deliberate module API dependency: a game is shown as an EditorTab (ADR 0110).
    api(project(":modules:editors:editor-area"))
    // Deliberate module dependency: the game view uses the editors' shared pieces FocusWhenShown (focus once shown),
    // WrappingToolbar and ToolbarGroup (its toolbar); no public signature has its types.
    implementation(project(":modules:editors:editor-core"))
    // Deliberate module dependency: the best scores and the last settings are kept in the shared data file
    // (ProjectDataStore, ADR 0101).
    implementation(project(":modules:project-data"))
    // Deliberate module dependency: the preferences are written on a named, logged thread (NamedThreads).
    implementation(project(":modules:background-tasks"))
    // Reads and writes the preferences (JSON).
    implementation(libs.jackson.databind)
    implementation(libs.spring.context)

    implementation(libs.ikonli.javafx)
    implementation(libs.ikonli.materialdesign2)

    // The view test presses the board (firePress) and reads the toolbar (toolbarIn, toolbarShape).
    testImplementation(testFixtures(project(":modules:games:game-core")))
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
