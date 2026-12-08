plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
    // MousePresses, ToolbarShape and ZoomEvents: the games' view tests build presses, key and zoom events and read the
    // shape of a toolbar (ADR 0208).
    `java-test-fixtures`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    modules("javafx.controls")
    // The test fixtures build mouse, key and zoom events, so they compile against the same platform jars.
    configurations = arrayOf("implementation", "testFixturesImplementation")
}

dependencies {
    // Deliberate module API dependency: Game.createTab returns an EditorTab, so every game and ide see its type.
    api(project(":modules:editors:editor-area"))
    // Deliberate module dependency: the shared toolbar pieces ToolbarGroup and fixedWidth (the zoom controls); no
    // public signature has its types.
    implementation(project(":modules:editors:editor-core"))
    // Deliberate module dependency: the last zoom and difficulty of a game are kept in the shared data file
    // (ProjectDataStore, ADR 0101).
    implementation(project(":modules:project-data"))
    // Deliberate module dependency: the preferences are written on a named, logged thread (NamedThreads).
    implementation(project(":modules:background-tasks"))
    // Reads and writes the preferences (JSON).
    implementation(libs.jackson.databind)
    implementation(libs.spring.context)

    implementation(libs.ikonli.javafx)
    implementation(libs.ikonli.materialdesign2)

    // ToolbarShape builds on the editors' WrappingToolbar and the toolbar probes (fullNodes) of editor-core.
    testFixturesImplementation(project(":modules:editors:editor-core"))
    testFixturesImplementation(testFixtures(project(":modules:editors:editor-core")))

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
