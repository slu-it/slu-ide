plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
    // FakeDrawing and fakePlantUmlFenceRenderer: the ide tests draw PlantUML fences with a fake engine.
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
    // Deliberate module API dependency: the viewer is a FileViewer whose source side is the public CodeEditors and
    // whose highlighting is a LanguageHighlighters bean on the core registry (ADR 0203).
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: the PlantUML preview is a PreviewFileViewer on the preview base (page frame,
    // zoom, exports), and PlantUmlFenceRenderer is a FenceRenderer of its registry (ADR 0203).
    api(project(":modules:editors:editor-preview"))
    // Deliberate module dependency: the source side of a preview knows the comment syntax of a file (CommentSyntax).
    implementation(project(":modules:text-editing"))
    // Deliberate module dependency: exports run as window tasks on logged threads (ADRs 0060, 0061).
    implementation(project(":modules:background-tasks"))
    // Deliberate module dependency: Graphviz's dot is looked up through the login shell (loginShellPrints, ADR 0193).
    implementation(project(":modules:login-shell"))
    implementation(libs.spring.context)
    // The PlantUML highlighter is line rules on RSyntaxHighlighter, which wraps RSyntaxTextArea's plain-text lexer.
    implementation(libs.rsyntaxtextarea)
    // Draws the diagrams in-process: the MIT build, with its stdlib (C4, icons, themes) inside the jar (ADR 0193).
    implementation(libs.plantuml.mit)

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The tests read the source's RichTextFX area (SourceArea).
    testImplementation(libs.richtextfx)
    // LogCapture for the log lines of a failed dot lookup and a failed render.
    testImplementation(project(":modules:test-support"))
    // The registry of the core languages (syntaxHighlighters) from editor-core's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
    // SourceArea, KeyPresses and MouseEvents from the preview base's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-preview")))
}
