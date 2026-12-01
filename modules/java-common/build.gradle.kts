plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.javafx)
    `java-library`
    // testJavaProjectSettings: the project settings with a synchronous dispatch, for the tests of java-editor.
    `java-test-fixtures`
}

javafx {
    // Maven Central publishes no Gradle metadata for JavaFX, so the plugin picks the platform jars.
    version = libs.versions.javafx.get()
    // JavaProjectSettings tells its listeners on the FX thread (Platform.runLater).
    modules("javafx.graphics")
}

dependencies {
    // Deliberate module API dependency: JavaProjectSettings keeps the project's JDK in its project data; its public
    // constructor takes the ProjectDataStore (ADR 0090, ADR 0179).
    api(project(":modules:project-data"))
    // Deliberate module dependency: the project JDK is JAVA_HOME of the user's login shell (loginShellPrints,
    // ADR 0087, ADR 0179).
    implementation(project(":modules:login-shell"))
    // JavaProjectSettings is a Spring @Component.
    implementation(libs.spring.context)

    // The fixtures resolve the module's dependencies (Jackson, through project-data) from the Spring Boot BOM, like the
    // main code.
    testFixturesImplementation(platform(libs.spring.boot.dependencies))
    testFixturesApi(project(":modules:project-data"))
}
