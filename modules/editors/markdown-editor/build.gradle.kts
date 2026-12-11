plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // javafx.web: the Markdown preview is a WebView (ADR 0016).
    modules("javafx.controls", "javafx.web")
}

dependencies {
    // Deliberate module API dependency: MarkdownFileViewer and MdxFileViewer are viewers on the editor base, the source
    // side of the preview is the public CodeEditors, and fenced code is highlighted through the SyntaxHighlighters
    // (ADR 0203).
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: the Markdown preview is a Preview on the preview base (page frame, fences,
    // zoom, folds, exports), and CommonMarkRendering implements its MarkdownRendering SPI (ADR 0016, ADR 0203).
    api(project(":modules:editors:editor-preview"))
    // Deliberate module API dependency: MarkdownEditingContribution is an IntelligenceContribution, which adds the
    // Markdown editing actions to the window's code editors as an extension (ADR 0145, ADR 0206).
    api(project(":modules:editors:editor-intelligence"))
    // Deliberate module dependency: the syntax-neutral editing helpers (edit targets and changes, document lines, the
    // Windows key rule, the image features behind Markdown's LinkSyntax) are the editors library markup-editing's,
    // shared with the other markup formats (ADR 0211). Not api: no public signature of this module has its types.
    implementation(project(":modules:editors:markup-editing"))
    // Deliberate module dependency: image downloads of the preview and the export run on logged threads (ADRs 0060,
    // 0061).
    implementation(project(":modules:background-tasks"))
    // Deliberate module dependency: the viewers state their comment syntax, the list indentation of the Markdown
    // editing actions takes the IndentStyle, and the word count what a word is, WordRules (text-editing, ADR 0213).
    implementation(project(":modules:text-editing"))
    // Deliberate module dependency: the contribution hands the window's project data to the image features, which
    // remember the folder of the last pasted image per project (ADR 0090, ADR 0206).
    implementation(project(":modules:project-data"))
    implementation(libs.spring.context)
    // The icons of the formatting buttons.
    implementation(libs.ikonli.javafx)
    implementation(libs.ikonli.materialdesign2)
    // Markdown preview: commonmark renders HTML, jsoup sanitises it (ADR 0016).
    implementation(libs.bundles.commonmark)
    implementation(libs.jsoup)
    // The math typesetter's messages are JSON (ADR 0017).
    implementation(libs.jackson.databind)
    // The highlighter's line rules run on RSyntaxTextArea's token types.
    implementation(libs.rsyntaxtextarea)

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // The tests read the source's RichTextFX area (SourceArea).
    testImplementation(libs.richtextfx)
    // Highlighted, for the highlighting tests; fullNodes and compactNodes of a toolbar group (ADR 0207).
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
    // SourceArea, FakeFenceRenderer and the rest of the preview base's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-preview")))
    // The marked-text notation (parseMarked, checkChange) and the RecordingEditor of the editing tests.
    testImplementation(testFixtures(project(":modules:editors:markup-editing")))
    // LinkEncodingTest writes real PNG files (pngBytes) for the preview to resolve.
    testImplementation(project(":modules:clipboard-images"))
    // Test-only dependency: AssetFences hands a page Mermaid's assets, which are real and handy for the tests of how a
    // page loads what its fences need (a drawing library, not a type module).
    testImplementation(project(":modules:editors:mermaid-rendering"))
}
