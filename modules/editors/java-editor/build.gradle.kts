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
    // Deliberate module API dependency: MavenTrustCheck is a ProjectTrustCheck (ADR 0053, ADR 0179).
    api(project(":modules:project-trust"))
    // Deliberate module API dependency: JdtlsLaunch.command returns a ServerCommand and JdtlsInstaller is a
    // ServerInstaller (ADR 0142, ADR 0179).
    api(project(":modules:language-servers"))
    // Deliberate module API dependency: the jdtls install, update check, smoke test and settings page are the shared
    // server-tool layer's (JdtlsInstaller, JdtlsUpdates, JavaSettings and JavaSettingsPage extend its classes;
    // ADR 0159, ADR 0179).
    api(project(":modules:server-tools"))
    // Deliberate module API dependency: jdtls and Lombok are installed by ToolInstallers; their InstallState and
    // InstalledTool are in JdtlsInstaller's API (ADR 0143, ADR 0179).
    api(project(":modules:local-models"))
    // Deliberate module dependency: the custom jdtls path and the maximum memory are stored in settings.properties
    // (ADR 0008, ADR 0067); JavaProjectSettingsPage is a ProjectSettingsPage and JdtlsSpec opens it through
    // ProjectSettingsOpeners.
    implementation(project(":modules:settings"))
    // Deliberate module API dependency: JdtlsSpec takes the JavaProjectSettings, and the spec and JavaSession the
    // ProjectJdk and JavaHomes, of the foundation module java-common (ADR 0179, ADR 0203).
    api(project(":modules:java-common"))
    // Deliberate module API dependency: JavaFileViewer is a CodeFileViewer on the editor base, and JdtlsLogExtension a
    // CodeEditorExtension that adds a banner (ADR 0108, ADR 0203).
    api(project(":modules:editors:editor-core"))
    // Deliberate module API dependency: JdtlsLogContribution is an IntelligenceContribution that adds the log
    // extension to the window's code intelligence (ADR 0145, ADR 0179).
    api(project(":modules:editors:editor-intelligence"))
    // Deliberate module dependency: JavaFileViewer knows the comment syntax of a file (CommentSyntax).
    implementation(project(":modules:text-editing"))
    // Deliberate module dependency: the library classes jdtls returns are cached below LibraryCode.JAVA_CLASSES_ROOT
    // (ADR 0150, ADR 0179).
    implementation(project(":modules:library-code"))
    // Deliberate module dependency: the workspace listing and deleting of the settings page and the session's threads run on
    // logged NamedThreads, and JdtlsInstaller runs on BackgroundTasks (ADR 0060).
    implementation(project(":modules:background-tasks"))
    // Reads the milestones index of download.eclipse.org (HTML) in the update check.
    implementation(libs.jsoup)
    implementation(libs.spring.context)

    // ServerToolFakes, HttpAnswer and the dialogs fake of the installer, update and settings page tests.
    testImplementation(testFixtures(project(":modules:server-tools")))
    // testJavaProjectSettings: the JavaProjectSettings over a project data store with a synchronous dispatch.
    testImplementation(testFixtures(project(":modules:java-common")))
    testImplementation(libs.testfx.core)
    testImplementation(libs.testfx.junit5)
}

tasks.test {
    // The real-jdtls smoke test runs only with SLUIDE_TEST_JDTLS: a set variable means "check this jdtls now", so the
    // task is never up to date then (a cached run would keep the skipped test).
    inputs.property("sluideTestJdtls", providers.environmentVariable("SLUIDE_TEST_JDTLS").orElse(""))
    outputs.upToDateWhen { System.getenv("SLUIDE_TEST_JDTLS") == null }
}
