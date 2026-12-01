plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
    // SchemaTestRefs: refs and schema files of the schema tests, shared with the ide's wiring tests.
    `java-test-fixtures`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // javafx.web: the previews are WebViews (ADRs 0016, 0017).
    modules("javafx.controls", "javafx.web")
    configurations = arrayOf("implementation", "testFixturesImplementation")
}

dependencies {
    // Deliberate module API dependency: the viewers are CodeFileViewers on the editor base, and the source side of
    // their previews is the public CodeEditors (ADR 0203).
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: the JSON and YAML previews are PreviewFileViewers on the preview base (page
    // frame, folds, copy formatted, zoom; ADR 0203).
    api(project(":modules:editors:editor-preview"))
    // Deliberate module API dependency: JsonYamlContribution is an IntelligenceContribution, and its sources are the
    // sources of the window's CodeIntelligence (ADR 0145, ADR 0203).
    api(project(":modules:editors:editor-intelligence"))
    // Deliberate module dependency: the source side of a preview and the formatting know the comment syntax and indent
    // style of a file (text-editing).
    implementation(project(":modules:text-editing"))
    // Deliberate module dependency: the live checks, key paths, formatting and anchors of JSON and YAML editors are
    // json-yaml's (ADR 0196, 0197, 0198, 0201).
    implementation(project(":modules:json-yaml"))
    // Deliberate module API dependency: JsonSchemas, SchemaUpdates and SchemaCopies take and give the bundled schemas,
    // the catalog, matching and the download cache (ADR 0200).
    api(project(":modules:json-schema"))
    // Deliberate module API dependency: ProjectSchemaChoices keeps the schema choice per project in the shared data
    // file (field `jsonSchemas`; ADR 0101, ADR 0200).
    api(project(":modules:project-data"))
    // Deliberate module API dependency: JsonYamlContribution takes the window's BackgroundTasks for Update Downloaded
    // Schemas and the downloads, ADRs 0060, 0061.
    api(project(":modules:background-tasks"))
    implementation(libs.spring.context)
    // The JSON preview and the fold state read JSON (ADR 0064).
    implementation(libs.jackson.databind)
    // The YAML preview reads SnakeYAML's event stream only, never constructing types (ADR 0079). No version here: the
    // Spring Boot BOM manages it.
    implementation(libs.snakeyaml)
    // The page frame and the sanitising of preview HTML are built with jsoup (ADR 0016).
    implementation(libs.jsoup)

    // The fixtures resolve the module's dependencies (Jackson, through project-data) from the Spring Boot BOM, like the
    // main code.
    testFixturesImplementation(platform(libs.spring.boot.dependencies))

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The tests read the source's RichTextFX area (SourceArea).
    testImplementation(libs.richtextfx)
    // The registry of the core languages (syntaxHighlighters) from editor-core's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
    // SourceArea, KeyPresses, MouseEvents and ZoomEvents from the preview base's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-preview")))
}
