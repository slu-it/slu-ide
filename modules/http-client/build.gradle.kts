plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    // The file viewers' API uses JavaFX types (FileView.node), which the compiler must see here as well.
    version = libs.versions.javafx.get()
    modules("javafx.controls")
}

dependencies {
    // Deliberate module API dependency: formatting responses and token requests run on a logged thread (ADR 0060), and
    // HttpClientSession's public constructor takes the window's BackgroundTasks (ADR 0061).
    api(project(":modules:background-tasks"))
    // Deliberate module API dependency: .http files are shown in the file viewers' code views, with their syntax
    // highlighters for request bodies and scripts.
    api(project(":modules:editors:editor-core"))
    // Contributes the requests family (cURL <-> .http request) to the Converting tool; both modules are in the editor
    // family (ADR 0115, 0116).
    implementation(project(":modules:converting"))
    // The completion of .http editors is an IntelligenceContribution to the window's code intelligence (ADR 0145);
    // api: the public contribution bean exposes its types.
    api(project(":modules:editors:editor-intelligence"))
    // Certificate passphrases can be saved encrypted with the one key of the saved secrets, and are listed on
    // Settings -> Secrets through its SavedSecretSource API (ADR 0122); api: the public SavedPassphrases takes Secrets
    // and implements SavedSecretSource.
    api(project(":modules:secrets"))
    // Saved passphrases are stored in the shared data file, ~/.sluide/shared.json (ADR 0101, 0122); api: the public
    // SavedPassphrases takes the ProjectDataStore.
    api(project(":modules:project-data"))
    implementation(libs.spring.context)
    implementation(libs.jackson.databind)
    // Toolbar and gutter icons: Material Design Icons, like the file explorer's (ADR 0012).
    implementation(libs.ikonli.javafx)
    implementation(libs.ikonli.materialdesign2)

    // Generic test helpers: LogCapture, collidingWith (ADR 0186).
    testImplementation(project(":modules:test-support"))
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The editor is a RichTextFX code area; the tests read its text.
    testImplementation(libs.richtextfx)

    // Test-only dependency: the tests build the registry of all languages, with the highlighters the viewers add.
    testImplementation(project(":modules:editors:simple-editors"))
    // The registry of the core languages (syntaxHighlighters) from editor-core's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
}
