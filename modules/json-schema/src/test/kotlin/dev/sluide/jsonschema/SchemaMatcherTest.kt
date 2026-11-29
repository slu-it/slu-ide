package dev.sluide.jsonschema

import dev.sluide.jsonschema.bundle.Bundle
import dev.sluide.jsonschema.store.DownloadLimits
import dev.sluide.jsonschema.store.TestHttpsServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path

/** The order of the matching: choice, `$schema`, modeline, Kubernetes, catalog; and what `$schema` may name. */
class SchemaMatcherTest {
    @TempDir
    lateinit var dir: Path
    private val server = TestHttpsServer()
    private val catalog = SchemaCatalog()

    @AfterEach
    fun stopServer() = server.close()

    private val cache get() = dir.resolve("cache")
    private val project get() = dir.resolve("project")

    private fun store() = SchemaStore(cache, server::client, DownloadLimits(), Bundle.default)

    private fun matcher(store: SchemaStore = store()) = SchemaMatcher(catalog, store)

    private fun entry(name: String) = catalog.entries().firstOrNull { it.name == name } ?: fail("no entry $name")

    private fun kind(name: String) = catalog.kubernetesKinds().firstOrNull { it.name == name } ?: fail("no kind $name")

    private fun file(relative: String): Path = project.resolve(relative).also { Files.createDirectories(it.parent) }

    private fun one(
        relative: String,
        text: String = "",
        hint: DocumentHints = DocumentHints(null, null, null),
        choice: SchemaChoice? = null,
        matcher: SchemaMatcher = matcher(),
        root: Path? = project,
    ): SchemaRef? = matcher.match(file(relative), text, listOf(hint), choice, root).single()

    private fun withSchema(value: String) = DocumentHints(value, null, null)

    // The order

    @Test
    fun `without anything to go by a file has no schema`() {
        assertNull(one("data.json"))
        assertEquals(emptyList<SchemaRef?>(), matcher().match(file("data.json"), "", emptyList(), null, project))
    }

    @Test
    fun `the catalog matches a file by its path`() {
        assertEquals(entry("package.json"), one("package.json"))
        assertEquals(entry("GitHub Workflow"), one(".github/workflows/ci.yml"))
        assertEquals(entry("Renovate"), one("renovate.json"))
        assertEquals(SchemaOrigin.NOT_AVAILABLE, one("renovate.json")?.source)
    }

    @Test
    fun `a catalog entry that points into a file matches no path`() {
        assertNull(one("roles/web/tasks/main.yml"))
        assertNull(one("playbook.yml"))
    }

    @Test
    fun `a relative path and a path outside any project match the same way`() {
        assertEquals(
            entry("package.json"),
            matcher().match(Path.of("package.json"), "", listOf(DocumentHints(null, null, null)), null, null).single(),
        )
        assertEquals(
            entry("GitHub Workflow"),
            matcher()
                .match(
                    Path.of(".github/workflows/ci.yml"),
                    "",
                    listOf(DocumentHints(null, null, null)),
                    null,
                    null,
                ).single(),
        )
    }

    @Test
    fun `Kubernetes by apiVersion and kind beats the catalog`() {
        val hint = DocumentHints(null, "apps/v1", "Deployment")
        assertEquals(kind("Deployment (apps/v1)"), one("deploy.yaml", hint = hint))
        // kustomization.yaml is a catalog entry, but this document says it is a Service.
        assertEquals(kind("Service (v1)"), one("kustomization.yaml", hint = DocumentHints(null, "v1", "Service")))
        assertEquals(entry("kustomization.yaml"), one("kustomization.yaml"))
    }

    @Test
    fun `an unknown kind or a missing half falls through to the catalog`() {
        assertNull(one("x.yaml", hint = DocumentHints(null, "example.com/v1", "Widget")))
        assertNull(one("x.yaml", hint = DocumentHints(null, "apps/v1", null)))
        assertNull(one("x.yaml", hint = DocumentHints(null, null, "Deployment")))
        assertNull(one("x.yaml", hint = DocumentHints(null, "v1", "Deployment")))
        assertEquals(
            entry("kustomization.yaml"),
            one("kustomization.yaml", hint = DocumentHints(null, "apps/v1", "Nope")),
        )
    }

    @Test
    fun `a schema key beats Kubernetes and the catalog`() {
        val hint = DocumentHints("https://json.schemastore.org/github-workflow.json", "apps/v1", "Deployment")
        assertEquals(entry("GitHub Workflow"), one("package.json", hint = hint))
    }

    @Test
    fun `the choice beats everything and no schema is a choice too`() {
        val hint = DocumentHints("https://json.schemastore.org/github-workflow.json", "apps/v1", "Deployment")
        val text = "# yaml-language-server: \$schema=https://json.schemastore.org/package.json\n"
        val chosen = entry("Helm Chart.yaml")
        assertEquals(chosen, one("package.json", text, hint, SchemaChoice(chosen)))
        assertNull(one("package.json", text, hint, SchemaChoice(null)))
    }

    @Test
    fun `the choice applies to every document of the file`() {
        val chosen = entry("Helm Chart.yaml")
        val hints = List(3) { DocumentHints(null, "apps/v1", "Deployment") }
        val result = matcher().match(file("x.yaml"), "", hints, SchemaChoice(chosen), project)
        assertEquals(listOf(chosen, chosen, chosen), result)
        assertEquals(listOf(null, null, null), matcher().match(file("x.yaml"), "", hints, SchemaChoice(null), project))
    }

    @Test
    fun `each document gets its own answer, in order`() {
        val hints =
            listOf(
                DocumentHints(null, "apps/v1", "Deployment"),
                DocumentHints(null, "v1", "Service"),
                DocumentHints(null, null, null),
                DocumentHints("https://json.schemastore.org/package.json", null, null),
            )
        val result = matcher().match(file("multi.yaml"), "", hints, null, project)
        assertEquals(listOf(kind("Deployment (apps/v1)"), kind("Service (v1)"), null, entry("package.json")), result)
    }

    // $schema values

    @Test
    fun `a bundled address names the catalog entry in any spelling`() {
        assertEquals(
            entry("package.json"),
            one("a.json", hint = withSchema("https://json.schemastore.org/package.json")),
        )
        assertEquals(
            entry("package.json"),
            one("a.json", hint = withSchema("https://www.schemastore.org/package.json")),
        )
        assertEquals(
            entry("package.json"),
            one("a.json", hint = withSchema("  https://www.schemastore.org/package.json#  ")),
        )
        assertEquals(
            entry("JSON Schema Draft 7"),
            one("a.json", hint = withSchema("http://json-schema.org/draft-07/schema#")),
        )
        assertEquals(
            entry("JSON Schema Draft 7"),
            one("a.json", hint = withSchema("https://json-schema.org/draft-07/schema")),
        )
    }

    @Test
    fun `a schema value with a pointer fragment gives no schema, a bare hash still names the schema`() {
        assertNull(one("a.json", hint = withSchema("https://example.com/s.json#/definitions/x")))
        assertNull(one("a.json", hint = withSchema("https://www.schemastore.org/package.json#/definitions/x")))
        assertNull(
            one("a.json", text = "# yaml-language-server: \$schema=https://example.com/s.json#/definitions/x\n"),
        )
        assertEquals(
            entry("JSON Schema Draft 7"),
            one("a.json", hint = withSchema("http://json-schema.org/draft-07/schema#")),
        )
    }

    @Test
    fun `the other spellings of a bundled SchemaStore address name the bundled schema too`() {
        listOf(
            "https://json.schemastore.org/package",
            "https://www.schemastore.org/package",
            "http://json.schemastore.org/package#",
            "https://raw.githubusercontent.com/SchemaStore/schemastore/master/src/schemas/json/package.json",
            "https://raw.githubusercontent.com/SchemaStore/schemastore/5e3e9063eb6dc7aec2bbe2cbbf851533610af7b7/src/schemas/json/package.json",
        ).forEach {
            val ref = one("a.json", hint = withSchema(it))
            assertEquals(entry("package.json"), ref, it)
            assertEquals(SchemaOrigin.BUNDLED, ref?.source, it)
        }
        assertEquals(entry("tsconfig.json"), one("a.json", hint = withSchema("https://json.schemastore.org/tsconfig")))
    }

    @Test
    fun `an address of a catalog entry that is not bundled is that entry, to download`() {
        val ref = one("a.json", hint = withSchema("https://www.schemastore.org/cargo.json"))
        assertEquals(entry("Cargo Manifest"), ref)
        assertEquals(SchemaOrigin.NOT_AVAILABLE, ref?.source)
    }

    @Test
    fun `an unknown https address is a ref to download that carries the address`() {
        val ref = one("a.json", hint = withSchema("https://example.com/schemas/thing.json"))
        assertEquals(
            SchemaRef(
                "https://example.com/schemas/thing.json",
                "thing.json",
                "https://example.com/schemas/thing.json",
                SchemaOrigin.NOT_AVAILABLE,
            ),
            ref,
        )
    }

    @Test
    fun `a downloaded address is a downloaded ref`() {
        server.json("/thing.json", """{"title":"Thing"}""")
        val store = store()
        val url = "${server.base}/thing.json"
        assertEquals(
            SchemaOrigin.NOT_AVAILABLE,
            one("a.json", hint = withSchema(url), matcher = matcher(store))?.source,
        )
        assertTrue(store.download(SchemaRef("x", "Thing", url, SchemaOrigin.NOT_AVAILABLE)) { false }.ok)

        val ref = one("a.json", hint = withSchema(url), matcher = matcher(store))
        assertEquals(SchemaOrigin.DOWNLOADED, ref?.source)
        assertEquals(url, ref?.url)
    }

    @Test
    fun `a catalog entry that was downloaded is a downloaded ref`() {
        val renovate = entry("Renovate")
        assertEquals(SchemaOrigin.NOT_AVAILABLE, one("renovate.json")?.source)
        seedCache(renovate.url!!, """{"title":"Renovate"}""")

        val ref = one("renovate.json")
        assertEquals(SchemaOrigin.DOWNLOADED, ref?.source)
        assertEquals(renovate.copy(source = SchemaOrigin.DOWNLOADED), ref)
        assertEquals(renovate.copy(source = SchemaOrigin.DOWNLOADED), one("a.json", hint = withSchema(renovate.url!!)))
    }

    @Test
    fun `a chosen catalog entry whose file is in the cache is a downloaded ref`() {
        val renovate = entry("Renovate")
        assertEquals(renovate, one("a.json", choice = SchemaChoice(renovate)))
        seedCache(renovate.url!!, """{"title":"Renovate"}""")

        assertEquals(renovate.copy(source = SchemaOrigin.DOWNLOADED), one("a.json", choice = SchemaChoice(renovate)))
        assertNull(one("a.json", choice = SchemaChoice(null)))
    }

    private fun seedCache(
        url: String,
        text: String,
    ) {
        val sha =
            dev.sluide.jsonschema.store.CacheIndex
                .sha256(text.toByteArray())
        Files.createDirectories(cache.resolve("files"))
        Files.writeString(cache.resolve("files/$sha.json"), text)
        Files.writeString(
            cache.resolve("index.json"),
            """{"version":1,"entries":[{"url":"$url","file":"$sha.json","fetched":"2026-01-01T00:00:00Z",""" +
                """"sha256":"$sha","bytes":${text.length},"root":true}]}""",
        )
    }

    @Test
    fun `a plain http address that is not a bundled alias is ignored`() {
        assertNull(one("a.json", hint = withSchema("http://example.com/schemas/thing.json")))
        assertNull(one("a.json", hint = withSchema("http://www.schemastore.org/cargo.json")))
        assertEquals(entry("package.json"), one("package.json", hint = withSchema("http://example.com/x.json")))
    }

    @Test
    fun `a value that is ignored lets the next rule decide`() {
        assertEquals(entry("package.json"), one("package.json", hint = withSchema("file:///etc/passwd")))
        assertEquals(entry("package.json"), one("package.json", hint = withSchema("   ")))
        assertEquals(kind("Pod (v1)"), one("x.yaml", hint = DocumentHints("javascript:alert(1)", "v1", "Pod")))
    }

    // Relative paths

    @Test
    fun `a relative path is a local file next to the document`() {
        val schema = file("schemas/my.schema.json")
        Files.writeString(schema, """{"type":"object"}""")
        val ref = one("config/app.json", hint = withSchema("../schemas/my.schema.json"))

        assertEquals(
            SchemaRef("file:${schema.toRealPath()}", "my.schema.json", null, SchemaOrigin.LOCAL_FILE),
            ref,
        )
        val sibling = file("config/own.json")
        Files.writeString(sibling, "{}")
        assertEquals("own.json", one("config/app.json", hint = withSchema("own.json"))?.name)
        assertEquals("own.json", one("config/app.json", hint = withSchema("./own.json"))?.name)
    }

    @Test
    fun `a relative path that is no readable file is ignored`() {
        assertNull(one("a.json", hint = withSchema("missing.json")))
        Files.createDirectories(file("folder.json"))
        assertNull(one("a.json", hint = withSchema("folder.json")))
        Files.write(file("big.json"), ByteArray(5 * 1024 * 1024 + 1) { ' '.code.toByte() })
        assertNull(one("a.json", hint = withSchema("big.json")))
        Files.write(file("limit.json"), ByteArray(5 * 1024 * 1024) { ' '.code.toByte() })
        assertEquals("limit.json", one("a.json", hint = withSchema("limit.json"))?.name)
    }

    @Test
    fun `a relative path that leaves the project is ignored, one that stays inside is read`() {
        Files.writeString(dir.resolve("outside.json"), "{}")
        Files.writeString(file("inside.json"), "{}")
        assertNull(one("config/app.json", hint = withSchema("../../outside.json")))
        assertNull(one("config/app.json", hint = withSchema("../../../etc/hostname")))
        assertEquals("inside.json", one("config/app.json", hint = withSchema("../inside.json"))?.name)
    }

    @Test
    fun `without a project the schema must be in the folder of the file or below it`() {
        Files.writeString(file("up.json"), "{}")
        Files.writeString(file("config/sub/down.json"), "{}")
        assertNull(one("config/app.json", hint = withSchema("../up.json"), root = null))
        assertEquals("down.json", one("config/app.json", hint = withSchema("sub/down.json"), root = null)?.name)
    }

    @Test
    fun `a symlink that points out of the project is ignored, one that stays inside names its target`() {
        val outside = Files.writeString(dir.resolve("outside.json"), "{}")
        val inside = Files.writeString(file("target.json"), "{}")
        Files.createSymbolicLink(project.resolve("out-link.json"), outside)
        Files.createSymbolicLink(project.resolve("in-link.json"), inside)
        assertNull(one("a.json", hint = withSchema("out-link.json")))
        val ref = one("a.json", hint = withSchema("in-link.json"))
        assertEquals("target.json", ref?.name)
        assertEquals("file:${inside.toRealPath()}", ref?.id)
    }

    @Test
    fun `a file of the system that is no schema is out of reach`() {
        assumeTrue(Files.exists(Path.of("/proc/self/environ")))
        assertNull(one("config/app.json", hint = withSchema("../".repeat(30) + "proc/self/environ")))
    }

    @Test
    fun `an absolute path is not read`() {
        val outside = Files.writeString(dir.resolve("outside.json"), "{}")
        assertNull(one("a.json", hint = withSchema(outside.toString())))
        assertNull(one("a.json", hint = withSchema("//${outside.toString().trimStart('/')}")))
    }

    @Test
    fun `a relative path with escapes is taken literally, not decoded`() {
        Files.writeString(dir.resolve("secret.json"), "{}")
        assertNull(one("a.json", hint = withSchema("%2e%2e/%2e%2e/secret.json")))
    }

    @Test
    fun `a relative path in a YAML modeline works the same`() {
        Files.writeString(file("s.json"), "{}")
        val ref = one("a.yaml", "# yaml-language-server: \$schema=s.json\na: 1\n")
        assertEquals(SchemaOrigin.LOCAL_FILE, ref?.source)
    }

    // Hostile values never become something fetchable

    @ParameterizedTest
    @ValueSource(
        strings = [
            "//example.com/a.json",
            "///etc/passwd",
            "/etc/passwd",
            "\\\\server\\share\\a.json",
            "C:\\a.json",
            "file:///etc/passwd",
            "FILE:///etc/passwd",
            "data:application/json,{}",
            "javascript:alert(1)",
            "ftp://example.com/a.json",
            "HTTPS://example.com/a.json",
            "Https://example.com/a.json",
            "https:/example.com/a.json",
            "https:example.com/a.json",
            "https://user:pw@example.com/a.json",
            "https://user@example.com/a.json",
            "https://example.com%2f@evil.test/a.json",
            "https://exa%6dple.com/a.json",
            "https://exa mple.com/a.json",
            "https://[::1]/a.json",
            "https://ex\u00e4mple.com/a.json",
            "https://example.com/a\u0000.json",
            "https://example.com:0/a.json",
            "http://example.com/a.json",
        ],
    )
    fun `a hostile address gives no schema and so no download`(value: String) {
        assertNull(one("data.json", hint = withSchema(value)), value)
        assertNull(one("data.yaml", "# yaml-language-server: \$schema=$value\na: 1\n"), value)
    }

    @Test
    fun `an https address with an empty fragment, a port and a query is kept as a plain download address`() {
        val ref = one("a.json", hint = withSchema("https://Example.com:8443/s/a.json?v=1#"))
        assertEquals("https://example.com:8443/s/a.json?v=1", ref?.url)
        assertEquals(SchemaOrigin.NOT_AVAILABLE, ref?.source)
    }

    // The YAML modeline

    private val workflowUrl = "https://json.schemastore.org/github-workflow.json"

    @Test
    fun `a modeline before the first content names the schema`() {
        val text = "# a note\n\n# yaml-language-server: \$schema=$workflowUrl\nname: x\n"
        assertEquals(entry("GitHub Workflow"), one("some.yaml", text))
        assertEquals(entry("GitHub Workflow"), one("some.yaml", "#yaml-language-server:\$schema=$workflowUrl\n"))
        assertEquals(
            entry("GitHub Workflow"),
            one("some.yaml", "# yaml-language-server : \$schema =  $workflowUrl  \r\nname: x\r\n"),
        )
        assertEquals(
            entry("GitHub Workflow"),
            one("some.yaml", "# yaml-language-server: \$schema=\"$workflowUrl\"\nname: x\n"),
        )
        assertEquals(
            entry("GitHub Workflow"),
            one("some.yaml", "---\n# yaml-language-server: \$schema=$workflowUrl\nname: x\n"),
        )
        assertEquals(
            entry("GitHub Workflow"),
            one("some.yaml", "%YAML 1.2\n# yaml-language-server: \$schema=$workflowUrl\n---\nname: x\n"),
        )
    }

    @Test
    fun `a modeline after content is just a comment`() {
        val text = "name: x\n# yaml-language-server: \$schema=$workflowUrl\n"
        assertNull(one("some.yaml", text))
        assertNull(one("some.yaml", "--- name: x\n# yaml-language-server: \$schema=$workflowUrl\n"))
    }

    @Test
    fun `a comment that is no modeline is ignored`() {
        assertNull(one("some.yaml", "# yaml-language-server: ${'$'}other=$workflowUrl\n"))
        assertNull(one("some.yaml", "# note yaml-language-server: \$schema=$workflowUrl\n"))
        assertNull(one("some.yaml", "# yaml-language-server: \$schema=\n"))
        assertNull(one("some.yaml", "key: value # yaml-language-server: \$schema=$workflowUrl\n"))
    }

    @Test
    fun `the schema key beats the modeline, a modeline beats Kubernetes`() {
        val text = "# yaml-language-server: \$schema=https://json.schemastore.org/package.json\n"
        assertEquals(entry("GitHub Workflow"), one("a.yaml", text, withSchema(workflowUrl)))
        assertEquals(entry("package.json"), one("a.yaml", text, DocumentHints(null, "apps/v1", "Deployment")))
    }

    @Test
    fun `a modeline at the top applies to every document without a modeline of its own`() {
        val text =
            "# yaml-language-server: \$schema=$workflowUrl\nname: a\n---\nname: b\n---\n" +
                "# yaml-language-server: \$schema=https://json.schemastore.org/package.json\nname: c\n"
        val hints = List(3) { DocumentHints(null, null, null) }
        val result = matcher().match(file("multi.yaml"), text, hints, null, project)
        assertEquals(listOf(entry("GitHub Workflow"), entry("GitHub Workflow"), entry("package.json")), result)
    }

    @Test
    fun `a modeline right after a separator belongs to that document only`() {
        val text = "name: a\n---\n# yaml-language-server: \$schema=$workflowUrl\nname: b\n---\nname: c\n"
        val hints = List(3) { DocumentHints(null, null, null) }
        assertEquals(
            listOf(null, entry("GitHub Workflow"), null),
            matcher().match(file("multi.yaml"), text, hints, null, project),
        )
    }

    @Test
    fun `a text of many comment lines is scanned in linear time and still finds its modeline`() {
        val text = "# c\n".repeat(300_000) + "# yaml-language-server: \$schema=$workflowUrl\n"
        val start = System.nanoTime()
        assertEquals(entry("GitHub Workflow"), one("big.yaml", text))
        assertTrue((System.nanoTime() - start) / 1_000_000 < 3000)
    }

    @Test
    fun `a text with many documents is scanned once per document, not once per line`() {
        val text = "a: 1\n---\n".repeat(20_000)
        val hints = List(200) { DocumentHints(null, null, null) }
        val start = System.nanoTime()
        assertEquals(200, matcher().match(file("many.yaml"), text, hints, null, project).size)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 5000)
    }

    @Test
    fun `the matcher returns refs the store can use`() {
        val store = store()
        val ref = one("package.json", matcher = matcher(store))
        assertNotNull(ref)
        assertTrue(store.isAvailable(ref!!))
    }
}
