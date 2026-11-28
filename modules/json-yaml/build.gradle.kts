plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

// JSON and YAML analysis with offsets for the editors (round 1: the checks behind the live diagnostics): a plain
// library without Spring and without JavaFX, so that any module can use it. JSON needs no dependencies (own scanner
// and parser).
