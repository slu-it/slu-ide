plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

dependencies {
    // Deliberate module dependency: a test's project, virtual environment and file kind are python-common's.
    implementation(project(":modules:python-common"))
    // Reads pytest's TOML config files (the tree of pyproject.toml, pytest.toml).
    implementation(libs.jackson.databind)
    implementation(libs.jackson.dataformat.toml)
}
