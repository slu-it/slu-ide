package dev.sluide.jsonschema.match

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/** The glob rules of the catalog's `fileMatch` lists, with SchemaStore's real patterns. */
class GlobTest {
    @ParameterizedTest(name = "{0} on {1} is {2}")
    @CsvSource(
        // A pattern without a slash is a file name, at any depth, never a part of one.
        "package.json, /p/package.json, true",
        "package.json, package.json, true",
        "package.json, /p/sub/package.json, true",
        "package.json, /p/mypackage.json, false",
        "package.json, /p/package.json.bak, false",
        "package.json, /p/package-json, false",
        ".babelrc, /p/.babelrc, true",
        "**/package.json, /p/package.json, true",
        "**/package.json, package.json, true",
        "**/package.json, /p/a/b/package.json, true",
        "**/package.json, /p/xpackage.json, false",
        // The wildcard stays inside one folder.
        "tsconfig*.json, /p/tsconfig.json, true",
        "tsconfig*.json, /p/tsconfig.build.json, true",
        "tsconfig*.json, /p/tsconfig/x.json, false",
        "tsconfig*.json, /p/tsconfig.jsonc, false",
        "tsconfig*.json, /p/my-tsconfig.json, false",
        // Workflows: the folder names are literal, the star is one file.
        "**/.github/workflows/*.yml, /p/.github/workflows/ci.yml, true",
        "**/.github/workflows/*.yml, .github/workflows/ci.yml, true",
        "**/.github/workflows/*.yml, /p/.github/workflows/sub/ci.yml, false",
        "**/.github/workflows/*.yml, /p/github/workflows/ci.yml, false",
        "**/.github/workflows/*.yml, /p/.github/workflows/ci.yaml, false",
        "**/.github/workflows/*.yml, /p/x.github/workflows/ci.yml, false",
        "**/.gitea/workflows/*.yaml, /p/.gitea/workflows/ci.yaml, true",
        // A slash pattern without ** in front matches at any depth too (VS Code's rule).
        ".github/workflows/*.yml, /p/.github/workflows/ci.yml, true",
        ".github/workflows/*.yml, /p/x.github/workflows/ci.yml, false",
        // A leading slash anchors at the start.
        "/p/package.json, /p/package.json, true",
        "/p/package.json, /q/p/package.json, false",
        // Compose.
        "**/docker-compose.yml, /p/docker-compose.yml, true",
        "**/docker-compose.*.yml, /p/docker-compose.override.yml, true",
        "**/docker-compose.*.yml, /p/docker-compose.yml, false",
        "**/compose.yaml, /p/sub/compose.yaml, true",
        "**/compose.*.yaml, /p/compose.prod.yaml, true",
        "**/compose.yaml, /p/mycompose.yaml, false",
        // `**` not before a slash runs across folders; before a slash it may be empty.
        "**/.github/workflow-templates/**.properties.json, /p/.github/workflow-templates/a.properties.json, true",
        "**/.github/workflow-templates/**.properties.json, /p/.github/workflow-templates/x/y/a.properties.json, true",
        "**/.github/workflow-templates/**.properties.json, /p/.github/workflow-templates/a.json, false",
        "**/*@*/**/settings-schema.json, /p/a@b/settings-schema.json, true",
        "**/*@*/**/settings-schema.json, /p/a@b/c/d/settings-schema.json, true",
        "**/*@*/**/settings-schema.json, /p/ab/settings-schema.json, false",
        "a/**, /p/a/b/c, true",
        "a/**, /p/a, false",
        // ? is one character, not a slash.
        "file?.json, /p/file1.json, true",
        "file?.json, /p/file.json, false",
        "file?.json, /p/file12.json, false",
        "a?b, /p/a/b, false",
        // Classes.
        "[ab].json, /p/a.json, true",
        "[ab].json, /p/c.json, false",
        "[a-c]x.json, /p/bx.json, true",
        "[a-c]x.json, /p/dx.json, false",
        "[!ab].json, /p/c.json, true",
        "[!ab].json, /p/a.json, false",
        "[^ab].json, /p/b.json, false",
        "[^ab].json, /p/z.json, true",
        // Alternatives.
        "'{a,b}.json', /p/a.json, true",
        "'{a,b}.json', /p/b.json, true",
        "'{a,b}.json', /p/c.json, false",
        "'x.{yml,yaml}', /p/x.yaml, true",
        "'x.{yml,yaml}', /p/x.json, false",
        // SchemaStore's own use of a negated alternative: every issue form but config.
        "**/.github/ISSUE_TEMPLATE/!(config).yml, /p/.github/ISSUE_TEMPLATE/bug.yml, true",
        "**/.github/ISSUE_TEMPLATE/!(config).yml, /p/.github/ISSUE_TEMPLATE/config.yml, false",
        "**/.github/ISSUE_TEMPLATE/!(config).yml, /p/.github/ISSUE_TEMPLATE/my-config.yml, true",
        "**/.github/ISSUE_TEMPLATE/!(config).yml, /p/.github/ISSUE_TEMPLATE/configx.yml, true",
        "**/.github/ISSUE_TEMPLATE/!(config).yml, /p/.github/ISSUE_TEMPLATE/config.yml.yml, true",
        "**/.github/ISSUE_TEMPLATE/!(config).yml, /p/.github/ISSUE_TEMPLATE/bug.yaml, false",
        "!(a|b).json, /p/a.json, false",
        "!(a|b).json, /p/b.json, false",
        "!(a|b).json, /p/c.json, true",
        "x!(a).json, /p/xa.json, false",
        "x!(a).json, /p/xb.json, true",
        // Characters that mean something in a regex are plain here.
        "a+b(1).json, /p/a+b(1).json, true",
        "a+b(1).json, /p/aab(1).json, false",
        "a.json, /p/axjson, false",
        "a^b, /p/a^b, true",
        // Windows separators are folder separators.
        "**/.github/workflows/*.yml, C:\\p\\.github\\workflows\\ci.yml, true",
        "**/.github/workflows/*.yml, C:\\p\\.github\\workflows\\x\\ci.yml, false",
    )
    fun `a pattern matches a path by the VS Code rules`(
        pattern: String,
        path: String,
        expected: Boolean,
    ) {
        assertEquals(expected, Glob(pattern).matches(path), "$pattern on $path")
    }

    @Test
    fun `matching is case sensitive`() {
        assertTrue(Glob("**/Chart.yaml").matches("/p/Chart.yaml"))
        assertFalse(Glob("**/Chart.yaml").matches("/p/chart.yaml"))
    }

    @Test
    fun `a dollar and a pipe are plain characters`() {
        assertTrue(Glob("a\$b").matches("/p/a\$b"))
        assertTrue(Glob("a|b").matches("/p/a|b"))
        assertFalse(Glob("a|b").matches("/p/a"))
    }

    @Test
    fun `a malformed class or brace is literal text, never an error`() {
        assertTrue(Glob("[ab.json").matches("/p/[ab.json"))
        assertTrue(Glob("a{b.json").matches("/p/a{b.json"))
        assertTrue(Glob("a!(b.json").matches("/p/a!(b.json"))
        assertFalse(Glob("[ab.json").matches("/p/a.json"))
    }

    @Test
    fun `a very long path is no match instead of a long wait`() {
        val path = "/" + "a/".repeat(100_000) + "package.json"
        assertFalse(Glob("**/package.json").matches(path))
    }

    @Test
    fun `many stars in one pattern finish quickly`() {
        val pattern = "**/" + "*a".repeat(30) + ".json"
        val start = System.nanoTime()
        assertFalse(Glob(pattern).matches("/p/" + "a".repeat(2000) + "b.json"))
        assertTrue((System.nanoTime() - start) / 1_000_000 < 2000)
    }

    @Test
    fun `a list matches when one pattern does`() {
        assertTrue(Globs.matchesAny(listOf("**/a.json", "**/b.json"), "/p/b.json"))
        assertFalse(Globs.matchesAny(listOf("**/a.json", "**/b.json"), "/p/c.json"))
        assertFalse(Globs.matchesAny(emptyList(), "/p/c.json"))
    }

    @Test
    fun `a negated pattern excludes what a positive one matched`() {
        val list = listOf("*.json", "!package.json")
        assertTrue(Globs.matchesAny(list, "/p/tsconfig.json"))
        assertFalse(Globs.matchesAny(list, "/p/package.json"))
        assertFalse(Globs.matchesAny(list, "/p/sub/package.json"))
    }

    @Test
    fun `a list of only negations matches nothing`() {
        assertFalse(Globs.matchesAny(listOf("!package.json"), "/p/a.json"))
    }
}
