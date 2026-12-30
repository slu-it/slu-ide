plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.javafx)
    `maven-publish`
}

javafx {
    version = libs.versions.javafx.get()
    modules("javafx.controls", "javafx.web")
}

springBoot {
    mainClass = "dev.sluide.ide.SluIdeLauncher"
    // META-INF/build-info.properties with the version for the window title; without the time, so it stays cacheable.
    buildInfo { excludes = setOf("time") }
}

dependencies {
    implementation(libs.spring.boot.starter)
    implementation(project(":modules:file-explorer"))
    // The Thoreau MCP window bean and its Project Settings page, found by component scan (ADR 0220).
    implementation(project(":modules:mcp"))
    // The editors' base: MainWindow and the diff and compare tabs use FileViewers, the code views and the diff views.
    implementation(project(":modules:editors:editor-core"))
    // The language viewers, .env and ignore-file editors, found by component scan; the window uses IgnoreRuleEffects.
    implementation(project(":modules:editors:simple-editors"))
    // The Markdown and MDX viewers, the Markdown highlighters and the MarkdownRendering bean: found by component scan
    // (ADR 0203).
    implementation(project(":modules:editors:markdown-editor"))
    // The JSON and YAML editors, previews and code intelligence: viewers found by component scan, the window's
    // JsonYamlContribution and the schema actions of the Code menu (ADR 0203).
    implementation(project(":modules:editors:json-yaml-editor"))
    // The XML, PEM and table (CSV, cookie jar) editors and previews: viewers found by component scan (ADR 0203).
    implementation(project(":modules:editors:xml-editor"))
    implementation(project(":modules:editors:pem-editor"))
    implementation(project(":modules:editors:table-editor"))
    // The KQL viewer and highlighter: a viewer and a LanguageHighlighters bean found by component scan (ADR 0203).
    implementation(project(":modules:editors:kql-editor"))
    // The Terraform (HCL) viewer and highlighter, found by component scan (ADR 0203).
    implementation(project(":modules:editors:hcl-editor"))
    // The GraphQL viewer and highlighter, found by component scan (ADR 0203).
    implementation(project(":modules:editors:graphql-editor"))
    // The TOML viewer and highlighter, found by component scan (ADR 0203).
    implementation(project(":modules:editors:toml-editor"))
    // The image, SVG and HTML viewers: found by component scan (ADR 0203).
    implementation(project(":modules:editors:image-editor"))
    implementation(project(":modules:editors:html-editor"))
    // Python: the viewer, the language server ty (TySpec, TyInstaller, TyUpdates) and Settings → Languages → Python are
    // found by component scan; the page opens release notes in the system browser (ADR 0144).
    implementation(project(":modules:editors:python-editor"))
    // Rust: rust-analyzer as a downloaded server tool (RustAnalyzerInstaller, RustAnalyzerUpdates, RustSettings) and
    // Settings → Languages → Rust are found by component scan; the page opens release notes in the system browser.
    implementation(project(":modules:editors:rust-editor"))
    // TypeScript and JavaScript: the viewers, the TypeScript 7 language server (TypeScriptSpec, TypeScriptInstaller,
    // TypeScriptUpdates) and Settings → Languages → TypeScript are found by component scan; the page opens release
    // notes in the system browser (ADR 0159).
    implementation(project(":modules:editors:typescript-editor"))
    // The PlantUML editor and preview, the PlantUML fence renderer of Markdown and notebooks, and the PlantUML engine:
    // beans found by component scan (ADR 0203).
    implementation(project(":modules:editors:plantuml-editor"))
    // The PlantUML fence tests draw with a fake engine (FakeDrawing, fakePlantUmlFenceRenderer).
    testImplementation(testFixtures(project(":modules:editors:plantuml-editor")))
    // Jupyter notebooks: the viewer is found by component scan and takes the Markdown preview's MarkdownRendering
    // bean (ADR 0017).
    implementation(project(":modules:editors:notebook-editor"))
    // testNotebookPage: the notebook page with the real Markdown, in NotebookMarkdownTest.
    testImplementation(testFixtures(project(":modules:editors:notebook-editor")))
    // The AsciiDoc viewer, its highlighter and the engine (AsciidoctorJ on JRuby): found by component scan, the engine
    // started when an AsciiDoc preview is first shown (ADR 0210).
    implementation(project(":modules:editors:asciidoc-editor"))
    // The Mermaid viewer, fence renderer and highlighter: found by component scan (ADR 0203).
    implementation(project(":modules:editors:mermaid-editor"))
    // The GitHub Actions workflow viewer (WorkflowFileViewer): found by component scan (ADR 0203).
    implementation(project(":modules:editors:github-actions-editor"))
    // The Bicep viewers, resource graph preview and highlighter: found by component scan (ADR 0203).
    implementation(project(":modules:editors:bicep-editor"))
    // The tests read Mermaid's assets in Markdown and notebook pages (MermaidAssets).
    testImplementation(project(":modules:editors:mermaid-rendering"))
    // The wiring tests build JsonSchemas and SchemaCopies around fake stores (SchemaTestRefs).
    testImplementation(testFixtures(project(":modules:editors:json-yaml-editor")))
    // MainWindow registers the LivePreview switch as a window service; the tests build the preview viewers with
    // FenceRenderers and MarkdownRendering from the preview base.
    implementation(project(":modules:editors:editor-preview"))
    // FakeFenceRenderer: the notebook tests with the real Markdown draw ```fake fences.
    testImplementation(testFixtures(project(":modules:editors:editor-preview")))
    implementation(project(":modules:editors:editor-area"))
    implementation(project(":modules:file-watcher"))
    implementation(project(":modules:terminal"))
    implementation(project(":modules:settings"))
    implementation(project(":modules:docker-sandbox"))
    implementation(project(":modules:git"))
    implementation(project(":modules:git-log"))
    // The Review window (ADR 0168): `ide` implements its `ReviewSource` over the git module and opens its windows.
    implementation(project(":modules:code-review"))
    implementation(project(":modules:http-client"))
    implementation(project(":modules:projects"))
    implementation(project(":modules:project-trust"))
    // MainWindow's fixtures and the explorer wiring use the ProjectDataStore (ADR 0090).
    implementation(project(":modules:project-data"))
    // The window's background tasks, shown under the file explorer (ADR 0061).
    implementation(project(":modules:background-tasks"))
    // The shared scratch files in every window's explorer and editor (ADR 0066).
    implementation(project(":modules:scratches"))
    // Deliberate module dependency: `ide` implements the workflow graph's `RemoteSources` over the git module's remote
    // source cache and registers it as a window service (ADR 0076).
    implementation(project(":modules:github-actions"))
    // CommandRunSession is a window bean, created per window; MainWindow registers it as a window service for the views
    // that run commands, and the window tests create it (ADR 0088).
    implementation(project(":modules:command-runs"))
    // The Gradle view of build files and its window session (ADR 0085).
    implementation(project(":modules:gradle"))
    // Crate version hints for Cargo.toml: the scanner, the crates.io index client and the hints (no Spring beans).
    implementation(project(":modules:cargo"))
    // The Tests tab: TestRuns is a window bean that WindowTestRuns wires (side, links, unsaved files) (ADR 0217).
    implementation(project(":modules:test-runs"))
    // Rust test runs: RustTests and RustTestLauncher are window beans for the explorer's Run Tests (ADR 0217).
    implementation(project(":modules:rust-tests"))
    // Python test and script runs: PythonTests and PythonTestLauncher are window beans for the explorer's Run Tests (ADR
    // 0218).
    implementation(project(":modules:python-tests"))
    // Needed only for the Spring bean: ShellScriptFileViewer is a FileViewer found by component scan (ADR 0089).
    implementation(project(":modules:shell-scripts"))
    // Find in Files (Shortcut+Shift+F): FindInFilesWiring creates one per window, the Navigate menu opens it (ADR 0177).
    implementation(project(":modules:find-in-files"))
    // The TODO panel at the right of every window; TodoPanel is a window bean, Todos a singleton (ADR 0102).
    implementation(project(":modules:todos"))
    // The Coloring tool: a tab opened from the Tools menu, one per window (ADR 0109, ADR 0110).
    implementation(project(":modules:coloring"))
    // The Codecs tool: a tab opened from the Tools menu, one per window (ADR 0110, ADR 0112).
    implementation(project(":modules:codecs"))
    // The Barcodes tool: a tab opened from the Tools menu, one per window (ADR 0110, ADR 0174).
    implementation(project(":modules:barcodes"))
    // The Converting tool: a tab opened from the Tools menu, one per window (ADR 0110, ADR 0115).
    implementation(project(":modules:converting"))
    // The type of a pasted text: Converting's data detection is wired in as a TextTypeSource, and the explorer's Paste
    // Text and File → New Scratch from Clipboard use the detector (ADR 0187, ADR 0188).
    implementation(project(":modules:text-types"))
    // Docker through its CLI: the window's DockerSession and the Docker settings page (ADR 0117).
    implementation(project(":modules:docker"))
    // The Databases tab of the Services menu: JDBC connections, consoles, results and the object tree (ADR 0121).
    implementation(project(":modules:databases"))
    // The Game extension point: every game's window bean is a Game, and the Games menu is built from them (ADR 0208).
    implementation(project(":modules:games:game-core"))
    // The Block Breaker game: its window bean in the Games menu and its preferences (ADRs 0140, 0208).
    implementation(project(":modules:games:game-blockbreaker"))
    // The Doubles game: its window bean in the Games menu and its preferences (ADRs 0136, 0208).
    implementation(project(":modules:games:game-doubles"))
    // The Minesweeper game: its window bean in the Games menu and its preferences (ADRs 0131, 0208).
    implementation(project(":modules:games:game-minesweeper"))
    // The Mini Golf game: its window bean in the Games menu and its preferences (ADRs 0152, 0208).
    implementation(project(":modules:games:game-minigolf"))
    // The Orbit Guard game: its window bean in the Games menu and its preferences (ADRs 0139, 0208).
    implementation(project(":modules:games:game-orbitguard"))
    // The Pipe Puzzle game: its window bean in the Games menu and its preferences (ADRs 0153, 0208).
    implementation(project(":modules:games:game-pipepuzzle"))
    // The Solitaire game: its window bean in the Games menu and its preferences (ADRs 0138, 0208).
    implementation(project(":modules:games:game-solitaire"))
    // The Sudoku game: its window bean in the Games menu and its preferences (ADRs 0137, 0208).
    implementation(project(":modules:games:game-sudoku"))
    // The Word Guess game: its window bean in the Games menu and its preferences (ADRs 0132, 0208).
    implementation(project(":modules:games:game-wordguess"))
    // The Help menu's Capture Diagnostics and the JFR ring buffer started with the app (ADR 0127).
    implementation(project(":modules:diagnostics"))
    // The Resource Monitor's recorder of JVM and child process samples, started and stopped with the app.
    implementation(project(":modules:resource-monitor"))
    // Audio and video files play in a file view with JavaFX Media; MediaPreferences and PlaybackCoordinator are
    // singletons (ADR 0123).
    implementation(project(":modules:media"))
    // EPUB files open in a reader tab with a Contents panel (ADR 0165).
    implementation(project(":modules:ebooks"))
    // PDF files open in a viewer tab with page images rendered by PDFBox (ADR 0192).
    implementation(project(":modules:pdf"))
    // The Read Aloud tool: a tab opened from the Tools menu, one per window; KokoroEngine and its settings page are found
    // by component scan (ADR 0124).
    implementation(project(":modules:speech"))
    implementation(project(":modules:translation"))
    // JShellWiring resolves the JDKs with JavaHomes and Jdks and reads the project's JDK with JavaProjectSettings, a bean
    // found by component scan (ADR 0179, ADR 0191).
    implementation(project(":modules:java-common"))
    // Finding cargo, Cargo roots, the cargo trust check and the cargo path setting, found by component scan;
    // WindowTestRuns tells a Rust file by isRustSource.
    implementation(project(":modules:rust-common"))
    // Java through the language server jdtls: the viewer, JdtlsSpec, JdtlsInstaller, JdtlsUpdates, the trust check for
    // Maven builds, Settings → Languages → Java and the jdtls log contribution are found by component scan; ide's main
    // code calls OutputIgnoreChecks (ADR 0179, ADR 0203).
    implementation(project(":modules:editors:java-editor"))
    // JShellFileViewer is found by component scan; JShellWiring builds the window's JShellWindow (ADR 0191).
    implementation(project(":modules:jshell"))
    // Every window has its LanguageServers (specs from Spring, its folder, trust and the FileWatcher), registered as a
    // window service and closed with the window (ADR 0142).
    implementation(project(":modules:language-servers"))
    // The editors' code intelligence: CodeIntelligence is a code editor extension, InstallPrompts a singleton found by
    // component scan (ADR 0145).
    implementation(project(":modules:editors:editor-intelligence"))
    // Saved secrets: values encrypted with one key in the OS secret store; Secrets is a singleton (ADR 0122).
    implementation(project(":modules:secrets"))
    // Thoreau's OS notifications: OsNotifications is a singleton found by component scan; MainWindow hands it to the
    // window's Thoreau MCP for notify (ADR 0221).
    implementation(project(":modules:os-notifications"))
    // Encrypted files: EncryptedFileViewer is a FileViewer and EncryptedFiles a singleton, both found by component scan
    // (ADR 0162).
    implementation(project(":modules:encrypted-files"))
    // Library code opens read-only: LibraryCodeSettings is a singleton found by component scan (ADR 0150).
    implementation(project(":modules:library-code"))
    // The explorer's Run item has a Material Design play icon, like the HTTP client's Run (ADR 0012).
    implementation(libs.ikonli.javafx)
    implementation(libs.ikonli.materialdesign2)

    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
    // File views are RichTextFX code areas; the tests read their text.
    testImplementation(libs.richtextfx)
    // The registry of the core languages (syntaxHighlighters) from editor-core's test fixtures.
    testImplementation(testFixtures(project(":modules:editors:editor-core")))
    // The Navigate menu's test binds a Python editor to an in-process fake language server.
    testImplementation(testFixtures(project(":modules:language-servers")))
    // The JShell wiring's test runs sessions on the module's fake agent, replaying its recordings.
    testImplementation(testFixtures(project(":modules:jshell")))
    // pythonTestsWritingTo: the window tests' PythonTests write their pytest runner into the test's folder.
    testImplementation(testFixtures(project(":modules:python-tests")))
}

// The fat jar contains the JavaFX natives of the build platform only (see docs/adr/0003), so every
// platform is published under its own artifactId: ide-linux-x64, ide-linux-aarch64, ide-mac-aarch64. Other systems
// (e.g. Windows) are not released (see ADR 0003), but can still configure and build locally (not tested); they get
// the first word of their OS name.
val platform: String =
    run {
        val os = System.getProperty("os.name").lowercase()
        val arch = System.getProperty("os.arch").lowercase()
        val osName =
            when {
                "linux" in os -> "linux"
                "mac" in os -> "mac"
                else -> os.substringBefore(' ')
            }
        val archName = if (arch == "aarch64" || arch == "arm64") "aarch64" else "x64"
        "$osName-$archName"
    }

// The ONNX Runtime jar of the speech module holds the natives of all platforms (about 50 MB); like the JavaFX natives,
// the fat jar keeps only the build platform's folder (ADR 0124). The module's own tests keep using the full jar. Other
// platforms (e.g. Windows) keep all natives.
val onnxRuntime =
    configurations.create("onnxRuntime") {
        isCanBeConsumed = false
        isTransitive = false
    }

dependencies { onnxRuntime(libs.onnxruntime) }

val onnxJars: FileCollection = onnxRuntime.incoming.files

val onnxNativeFolder: String? =
    mapOf("linux-x64" to "linux-x64", "linux-aarch64" to "linux-aarch64", "mac-aarch64" to "osx-aarch64")[platform]

if (onnxNativeFolder != null) {
    val onnxRuntimeForPlatform =
        tasks.register<Jar>("onnxRuntimeForPlatform") {
            description = "The ONNX Runtime jar with the natives of the build platform only."
            val jars = onnxJars
            // The original file name, so that the fat jar lists the same library.
            archiveFileName = provider { jars.singleFile.name }
            destinationDirectory = layout.buildDirectory.dir("onnxruntime")
            from({ zipTree(jars.singleFile) }) {
                // Natives of other platforms, and the debug symbols (.dSYM) of the macOS ones.
                exclude("ai/onnxruntime/native/*/**")
                exclude("META-INF/MANIFEST.MF")
            }
            from({ zipTree(jars.singleFile) }) {
                include("ai/onnxruntime/native/$onnxNativeFolder/**")
                exclude("**/*.dSYM/**")
            }
        }
    // Resolves nothing until the jar is built: creating the task (e.g. to list it) stays cheap.
    tasks.bootJar {
        val jars = onnxJars
        val runtimeJars =
            configurations.runtimeClasspath
                .get()
                .incoming.files
        doFirst {
            val original = jars.files
            check(runtimeJars.files.any { it in original }) {
                "onnxruntime is not on the runtime classpath as ${original.map { it.name }}"
            }
        }
        val bootClasspath = classpath ?: files()
        setClasspath(files(bootClasspath.filter { file -> file !in jars.files }, onnxRuntimeForPlatform))
    }
}

// Lingua's jar holds five n-gram model files per language (about 80 MB); the translation module detects in
// low-accuracy mode, which reads the uni-, bi- and trigrams only (5.6 MB), so the fat jar drops the quadri- and
// fivegrams (ADR 0126). The module's own tests keep using the full jar.
val lingua =
    configurations.create("lingua") {
        isCanBeConsumed = false
        isTransitive = false
    }

dependencies { lingua(libs.lingua) }

val linguaJars: FileCollection = lingua.incoming.files

val linguaSmallModels =
    tasks.register<Jar>("linguaSmallModels") {
        description = "Lingua's jar without the quadrigram and fivegram models."
        val jars = linguaJars
        // The original file name, so that the fat jar lists the same library.
        archiveFileName = provider { jars.singleFile.name }
        destinationDirectory = layout.buildDirectory.dir("lingua")
        from({ zipTree(jars.singleFile) }) {
            exclude("language-models/*/quadrigrams.json", "language-models/*/fivegrams.json")
            exclude("META-INF/MANIFEST.MF")
        }
    }

// Lazy like the ONNX Runtime swap above.
tasks.bootJar {
    val jars = linguaJars
    val runtimeJars =
        configurations.runtimeClasspath
            .get()
            .incoming.files
    doFirst {
        val original = jars.files
        check(runtimeJars.files.any { it in original }) {
            "lingua is not on the runtime classpath as ${original.map { it.name }}"
        }
    }
    val bootClasspath = classpath ?: files()
    setClasspath(files(bootClasspath.filter { file -> file !in jars.files }, linguaSmallModels))
}

// AsciidoctorJ (ADR 0210): JRuby loads the Asciidoctor gem from the asciidoctorj jar as a file, which a jar nested in
// the fat jar is not, so Spring Boot unpacks that jar to a temp folder at start. JRuby's native access (jffi) asks for
// Enable-Native-Access, which the launcher reads from the fat jar's manifest.
tasks.bootJar {
    requiresUnpack("**/asciidoctorj-*.jar")
    manifest { attributes("Enable-Native-Access" to "ALL-UNNAMED") }
}

// Native app with its own Java runtime (docs/adr/0011-native-app-packaging.md): `jpackageImage` builds Thoreau.app on
// macOS (a launcher folder on Linux), `jpackageDmg` a disk image with it (macOS only). jpackage cannot cross-build,
// so like the fat jar it is made on each platform for that platform.
val jdkHome =
    javaToolchains
        .launcherFor { languageVersion = JavaLanguageVersion.of(libs.versions.java.get()) }
        .map { it.metadata.installationPath }
val isMac = "mac" in System.getProperty("os.name").lowercase()

// The JDK modules the code needs, so the bundled runtime contains only those. jdeps prints them on the last line.
// Every jar is analysed except Lingua's: its module descriptor (in META-INF/versions/9) requires `okio`, which is only an
// automatic module (a manifest name), so jdeps stops with "Module okio not found". Lingua stays on the class path, and
// its descriptor requires no JDK module but java.base, which every runtime has.
val appModulesFile = layout.buildDirectory.file("jpackage/modules.txt")
val appModules =
    tasks.register<Exec>("appModules") {
        description = "Lists the JDK modules the application needs (jdeps)."
        val jars = files(tasks.jar, configurations.runtimeClasspath)
        val javaVersion = libs.versions.java.get()
        inputs.files(jars)
        outputs.file(appModulesFile)
        executable(jdkHome.get().file("bin/jdeps").asFile)
        argumentProviders.add {
            listOf(
                "--ignore-missing-deps",
                "--print-module-deps",
                "--multi-release",
                javaVersion,
                "--class-path",
                jars.asPath,
            ) + jars.filterNot { it.name.startsWith("lingua-") }.map { it.path }
        }
        val output = appModulesFile
        doFirst { standardOutput = output.get().asFile.outputStream() }
        // jdeps prints its errors to the output file too; without this the build only says "exit value 2".
        isIgnoreExitValue = true
        doLast {
            if (executionResult.get().exitValue != 0) {
                throw GradleException(
                    "jdeps failed:\n" +
                        output
                            .get()
                            .asFile
                            .readText()
                            .trim(),
                )
            }
        }
    }

// Packaging runs appModules only when building the app image; `check` runs it too, so CI notices a jar jdeps rejects.
tasks.named("check") { dependsOn(appModules) }

val jpackageInput =
    tasks.register<Sync>("jpackageInput") {
        from(tasks.bootJar)
        into(layout.buildDirectory.dir("jpackage/input"))
    }

// macOS requires the first number of the app version to be at least 1; before 1.0 jpackage's default 1.0 is used there.
val appVersion = version.toString().substringBefore('-').takeUnless { isMac && it.startsWith("0.") }

fun registerJpackage(
    name: String,
    type: String,
    taskDescription: String,
) = tasks.register<Exec>(name) {
    description = taskDescription
    group = "distribution"
    val destination = layout.buildDirectory.dir("jpackage/$type")
    val mainJar = tasks.bootJar.flatMap { it.archiveFileName }
    val modules = appModulesFile
    val input = jpackageInput.map { it.destinationDir }
    val version = appVersion
    val mac = isMac
    // The logo, rendered from packaging/thoreau.svg by packaging/render-icon.sh: .icns on macOS, PNG on Linux.
    val icon = layout.projectDirectory.file(if (mac) "packaging/Thoreau.icns" else "packaging/thoreau-512.png")
    inputs.files(jpackageInput, appModules, icon)
    outputs.dir(destination)
    executable(jdkHome.get().file("bin/jpackage").asFile)
    argumentProviders.add {
        buildList {
            addAll(listOf("--type", type, "--name", "Thoreau", "--dest", destination.get().asFile.path))
            addAll(listOf("--input", input.get().path, "--main-jar", mainJar.get()))
            // Added to what jdeps finds: modules only loaded at runtime (charsets, zip file systems), and the JShell
            // engine's (the agent runs in a JVM started from this runtime, ADR 0191; jdeps cannot see its classes).
            val extra =
                listOf(
                    "jdk.unsupported",
                    "jdk.charsets",
                    "jdk.zipfs",
                    "jdk.jshell",
                    "jdk.compiler",
                    "jdk.jdi",
                    "jdk.jdwp.agent",
                )
            val found =
                modules
                    .get()
                    .asFile
                    .readLines()
                    .last(String::isNotBlank)
                    .split(",")
            addAll(listOf("--add-modules", (found + extra).distinct().joinToString(",")))
            // JRuby (AsciidoctorJ, ADR 0210) uses sun.misc.Unsafe and native access; without these the JDK warns on
            // stderr at its start. The native-access flag repeats the jar manifest's for the launcher.
            addAll(listOf("--java-options", "--sun-misc-unsafe-memory-access=allow"))
            addAll(listOf("--java-options", "--enable-native-access=ALL-UNNAMED"))
            // jpackage's defaults without `--strip-native-commands`, plus compression (ADR 0011). Native commands stay,
            // so the runtime has bin/java for the JShell engine; lib/ct.sym (javac --release) and Debian's
            // *.debuginfo files are left out.
            val jlinkOptions =
                "--strip-debug --no-man-pages --no-header-files --compress zip-6 " +
                    "--exclude-files **/lib/ct.sym,**.debuginfo"
            addAll(listOf("--jlink-options", jlinkOptions))
            addAll(listOf("--vendor", "Thoreau", "--description", "A lightweight IDE"))
            addAll(listOf("--icon", icon.asFile.path))
            version?.let { addAll(listOf("--app-version", it)) }
            if (mac) addAll(listOf("--mac-package-identifier", "dev.sluide.ide", "--mac-package-name", "Thoreau"))
        }
    }
    // jpackage refuses to overwrite an existing app or image.
    doFirst { destination.get().asFile.deleteRecursively() }
}

registerJpackage(
    "jpackageImage",
    "app-image",
    "Builds the native app with its own Java runtime (Thoreau.app on macOS).",
)
registerJpackage("jpackageDmg", "dmg", "Builds a macOS disk image with Thoreau.app.").configure {
    val mac = isMac
    onlyIf("running on macOS") { mac }
}

publishing {
    publications {
        create<MavenPublication>("fatJar") {
            artifactId = "ide-$platform"
            artifact(tasks.bootJar)
        }
    }
    repositories {
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/slu-it/slu-ide")
            credentials {
                username = System.getenv("GITHUB_ACTOR")
                password = System.getenv("GITHUB_TOKEN")
            }
        }
    }
}
