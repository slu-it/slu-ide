package dev.sluide.jsonyaml

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FileKindsTest {
    @ParameterizedTest
    @CsvSource(
        "a.jsonl,LINES",
        "a.NDJSON,LINES",
        "a.jsonc,JSONC",
        "tsconfig.json,JSONC",
        "sub/dir/tsconfig.json,JSONC",
        "tsconfig.base.json,JSONC",
        "jsconfig.json,JSONC",
        ".vscode/settings.json,JSONC",
        "devcontainer.json,JSONC",
        ".devcontainer.json,JSONC",
        ".babelrc,JSONC",
        ".jshintrc,JSONC",
        ".eslintrc.json,JSONC",
        "settings.json,STRICT",
        ".vscode/sub/settings.json,STRICT",
        "a.JSON,STRICT",
        "a.geojson,STRICT",
        "terraform.tfstate,STRICT",
        "Pipfile.lock,STRICT",
        "main.tf.json,STRICT",
        "http-client.env.json,STRICT",
        "http-client.private.env.json,STRICT",
        "tsconfig.geojson,STRICT",
        "/settings.json,STRICT",
        "/.vscode/settings.json,JSONC",
    )
    fun `dialect of a JSON file`(
        path: String,
        expected: JsonDialect,
    ) = assertEquals(expected, jsonDialectOf(Path.of(path)))

    @ParameterizedTest
    @CsvSource("a.json5", "notes.txt", "tsconfig.txt", ".vscode/notes.txt", "a.yaml", "json", "Pipfile", "a.lock")
    fun `no dialect for other files`(path: String) = assertNull(jsonDialectOf(Path.of(path)))

    @ParameterizedTest
    @CsvSource("a.yml,true", "a.YAML,true", "dir/b.yaml,true", "a.json,false", "yaml,false", "a.yml.txt,false")
    fun `yaml files`(
        path: String,
        expected: Boolean,
    ) = assertEquals(expected, isYamlFile(Path.of(path)))

    @Test
    fun `a path without a name has no dialect`() = assertNull(jsonDialectOf(Path.of("/")))
}
