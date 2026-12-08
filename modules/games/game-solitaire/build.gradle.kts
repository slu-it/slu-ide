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
    // Deliberate module API dependency: the Solitaire bean takes the shared GameZoomPreferences in its public
    // constructor; the views use GameClock, formatTime, PauseOverlay, TabVisibility, FitArea, GameZoomControls,
    // focusBoardOnPress, the WIDEST_* widths and keepDragsOn (ADR 0208).
    api(project(":modules:games:game-core"))
    // Deliberate module API dependency: a game is shown as an EditorTab (ADR 0110).
    api(project(":modules:editors:editor-area"))
    // Deliberate module dependency: the game view uses the editors' shared pieces FocusWhenShown (focus once shown),
    // WrappingToolbar and ToolbarGroup (its toolbar) and fixedWidth and cutAtWidth (its fixed-width labels); no public
    // signature has its types.
    implementation(project(":modules:editors:editor-core"))
    // Deliberate module dependency: the last settings and the best times are kept in the shared data file (ADR 0138).
    implementation(project(":modules:project-data"))
    // Deliberate module dependency: the preferences are written on a named, logged thread (NamedThreads).
    implementation(project(":modules:background-tasks"))
    // Reads and writes the preferences (JSON).
    implementation(libs.jackson.databind)
    implementation(libs.spring.context)

    implementation(libs.ikonli.javafx)
    implementation(libs.ikonli.materialdesign2)

    // The toolbar probes (drawnText, widthsWith) from editor-core's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
    // firePress, fireMouse, toolbarIn, labelIn, toolbarShape: the events and the toolbar shape of the view tests.
    testImplementation(testFixtures(project(":modules:games:game-core")))
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
