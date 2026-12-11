plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
    // Highlighted and the core languages' SyntaxHighlighters: tests of the language viewers and of other modules.
    `java-test-fixtures`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    modules("javafx.controls")
    // The test fixtures use the highlighters' spans and styles, so they compile against the same platform jars.
    configurations = arrayOf("implementation", "testFixturesImplementation")
}

dependencies {
    // Deliberate module dependency: highlighting and the status line's word and size counts run on logged threads
    // (ADR 0060, ADR 0213).
    implementation(project(":modules:background-tasks"))
    implementation(libs.spring.context)
    // Deliberate module dependency: code views read, edit and save text with its encoding (UTF-8, else Windows-1252),
    // line endings and changes on disk (text-editing). An api dependency: ExtensibleCodeEditor's positions are
    // text-editing's TextPosition (ADR 0141).
    api(project(":modules:text-editing"))
    // Deliberate module dependency: the soft wrap switch of the editors and the status line metrics the user hides are
    // kept in the shared data file; SoftWrap and SharedStatusLineChoices take the ProjectDataStore (ADR 0101, ADR 0130,
    // ADR 0213).
    implementation(project(":modules:project-data"))
    // Deliberate module API dependency: EditorSettingsPage is a SettingsPage (ADR 0008, ADR 0067).
    api(project(":modules:settings"))
    // Deliberate module dependency: library code opens read-only (ADR 0150).
    implementation(project(":modules:library-code"))
    // Code views: RichTextFX renders, RSyntaxTextArea only provides its lexers (ADR 0005).
    implementation(libs.richtextfx)
    implementation(libs.rsyntaxtextarea)
    // Toolbar icons of the find bar and the diff views: Material Design Icons, like the file explorer's (ADR 0012).
    implementation(libs.ikonli.javafx)
    implementation(libs.ikonli.materialdesign2)

    // The fixtures build the registry with Spring (from the Spring Boot BOM, like the main code) and assert with
    // kotlin.test, like the tests that use Highlighted.
    testFixturesImplementation(platform(libs.spring.boot.dependencies))
    testFixturesImplementation(libs.spring.context)
    testFixturesImplementation(libs.kotlin.test.junit5)
    testFixturesImplementation(libs.testfx.core)
    // CodeViewDriver gives the tests of the language viewers the text area of the code view.
    testFixturesImplementation(libs.richtextfx)

    // Generic test helpers: LogCapture (ADR 0186).
    testImplementation(project(":modules:test-support"))
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}
