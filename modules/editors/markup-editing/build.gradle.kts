plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
    // The marked-text notation and the recording editor, for the tests of the markup type modules (ADR 0211).
    `java-test-fixtures`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    modules("javafx.controls")
    // The test fixtures build selections (IndexRange) and a recording editor, so they compile against the same jars.
    configurations = arrayOf("implementation", "testFixturesImplementation")
}

dependencies {
    // Deliberate module API dependency: the edits of a TextChange are the editor base's OffsetEdits, and the image
    // features extend the window's code editors as a CodeEditorExtension (ADR 0203, ADR 0211).
    api(project(":modules:editors:editor-core"))
    // Deliberate module dependency: Insert Image… shows the image chooser with the intelligence's source chooser
    // (showSourceChooser, SourceChoice) (ADR 0206).
    implementation(project(":modules:editors:editor-intelligence"))
    // Deliberate module API dependency: an EditingTarget states its IndentStyle (text-editing).
    api(project(":modules:text-editing"))
    // Deliberate module API dependency: ImageSupport remembers the folder of the last pasted image in the project data
    // (ADR 0090, ADR 0206); its public constructor takes the ProjectDataStore.
    api(project(":modules:project-data"))
    // Deliberate module API dependency: the image scan and the saving of a pasted image run as background tasks on
    // named threads (ADRs 0060, 0061); ImageSupport's public constructor takes the BackgroundTasks.
    api(project(":modules:background-tasks"))
    // Deliberate API dependency: the toolbar and menu plumbing shared by the formats (FormatToolbar, ToolbarSpec) takes
    // the formats' icons (Ikon) and makes FontIcon buttons (ADR 0207, 0212).
    api(libs.ikonli.javafx)
    // Deliberate module dependency: Paste Image reads the clipboard image, encodes it as PNG and names the file
    // (ADR 0167, ADR 0206), as the explorer does.
    implementation(project(":modules:clipboard-images"))

    // The fixtures assert with kotlin.test and give the parameterized tests their cases; project-data's Jackson takes
    // its version from the Spring Boot BOM there too.
    testFixturesImplementation(platform(libs.spring.boot.dependencies))
    testFixturesImplementation(libs.kotlin.test.junit5)
    testFixturesImplementation(libs.junit.jupiter.params)

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The UI tests read the code view's RichTextFX area.
    testImplementation(libs.richtextfx)
    // The icons of the toolbar specs in FormatToolbarUiTest (a FontIcon needs an icon pack to resolve its code).
    testImplementation(libs.ikonli.materialdesign2)
    // KotlinSampleViewer, a code view to extend, and press, a key through the window (editor-core's fixtures).
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
}
