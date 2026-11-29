package dev.sluide.jsonschema

import dev.sluide.jsonschema.match.GlobSet
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/** The pinned SchemaStore catalog and the Kubernetes kinds of the bundle. */
class SchemaCatalogTest {
    private val catalog = SchemaCatalog()

    private fun entry(name: String) =
        catalog.entries().singleOrNull { it.name == name } ?: fail("no catalog entry named $name")

    @Test
    fun `the catalog has every entry of the pinned SchemaStore catalog with its fields`() {
        val entries = catalog.catalogEntries()
        assertEquals(1619, entries.size)
        assertEquals(1619, catalog.entries().size)
        assertEquals(1619, entries.map { it.ref.name }.toSet().size)
        val workflow = entries.singleOrNull { it.ref.name == "GitHub Workflow" } ?: fail("no workflow entry")
        assertEquals("catalog:GitHub Workflow", workflow.ref.id)
        assertEquals("https://www.schemastore.org/github-workflow.json", workflow.ref.url)
        assertTrue(workflow.description!!.isNotBlank())
        assertTrue("**/.github/workflows/*.yml" in workflow.fileMatch, workflow.fileMatch.toString())
        // An entry without fileMatch has none.
        assertEquals(
            emptyList<String>(),
            entry("GitHub Pages Jekyll").let {
                entries
                    .first { e ->
                        e.ref == it
                    }.fileMatch
            },
        )
    }

    @Test
    fun `an entry is bundled when the bundle answers to its address as a whole file`() {
        assertEquals(SchemaOrigin.BUNDLED, entry("package.json").source)
        assertEquals(SchemaOrigin.BUNDLED, entry("GitHub Workflow").source)
        assertEquals(SchemaOrigin.BUNDLED, entry("docker-compose.yml").source)
        assertEquals(SchemaOrigin.BUNDLED, entry("gitlab-ci").source)
        assertEquals(SchemaOrigin.BUNDLED, entry("JSON Schema Draft 7").source)
        assertEquals(SchemaOrigin.NOT_AVAILABLE, entry("Renovate").source)
        assertEquals(SchemaOrigin.NOT_AVAILABLE, entry("Cargo Manifest").source)
    }

    @Test
    fun `an entry whose address points into a file is left out, so no file matches it`() {
        val names = catalog.entries().map { it.name }
        listOf("Ansible Tasks File", "Ansible Playbook", "app-definition.yaml").forEach { assertTrue(it !in names, it) }
        assertTrue(catalog.entries().none { '#' in it.url.orEmpty() && it.url.orEmpty().substringAfter('#') != "" })
        assertNull(catalog.forPath("/p/roles/web/tasks/main.yml"))
        assertNull(catalog.forPath("/p/roles/web/handlers/main.yaml"))
        assertNull(catalog.forPath("/p/playbook.yml"))
        assertNull(catalog.forPath("/p/playbooks/site.yml"))
    }

    @Test
    fun `the Kubernetes kinds are bundled refs named by kind and API version`() {
        val kinds = catalog.kubernetesKinds()
        assertEquals(26, kinds.size)
        val deployment = kinds.firstOrNull { it.name == "Deployment (apps/v1)" } ?: fail("no Deployment")
        assertEquals("urn:sluide:k8s:apps/v1:Deployment", deployment.id)
        assertEquals(SchemaOrigin.BUNDLED, deployment.source)
        assertNull(deployment.url)
        assertNotNull(kinds.singleOrNull { it.name == "Pod (v1)" })
        assertNotNull(kinds.singleOrNull { it.name == "ClusterRoleBinding (rbac.authorization.k8s.io/v1)" })
        assertEquals(deployment, catalog.kubernetes("apps/v1", "Deployment"))
        assertNull(catalog.kubernetes("apps/v1", "Nope"))
        assertNull(catalog.kubernetes("v1", "Deployment"))
    }

    @Test
    fun `a bundled address gives the catalog ref of the entry that names it`() {
        val byAlias = catalog.refForUrl("https://json.schemastore.org/package.json")
        assertEquals(entry("package.json"), byAlias)
        assertEquals(entry("package.json"), catalog.refForUrl("https://www.schemastore.org/package.json"))
        assertEquals(entry("JSON Schema Draft 7"), catalog.refForUrl("https://json-schema.org/draft-07/schema"))
    }

    @Test
    fun `a bundled address no catalog entry names gives a bare bundled ref`() {
        val ref = catalog.refForUrl("https://json-schema.org/draft/2020-12/meta/core")
        assertEquals(SchemaOrigin.BUNDLED, ref.source)
        assertEquals("https://json-schema.org/draft/2020-12/meta/core", ref.id)
        assertEquals("https://json-schema.org/draft/2020-12/meta/core", ref.url)
        assertEquals("core", ref.name)
    }

    @Test
    fun `an address of a catalog entry that is not bundled gives that entry`() {
        assertEquals(entry("Cargo Manifest"), catalog.refForUrl("https://www.schemastore.org/cargo.json"))
        assertEquals(entry("Cargo Manifest"), catalog.refForUrl("https://json.schemastore.org/cargo.json"))
    }

    @Test
    fun `an address the catalog does not know gives a bare ref to download`() {
        val ref = catalog.refForUrl("https://example.com/schemas/thing.schema.json")
        assertEquals(
            SchemaRef(
                "https://example.com/schemas/thing.schema.json",
                "thing.schema.json",
                "https://example.com/schemas/thing.schema.json",
                SchemaOrigin.NOT_AVAILABLE,
            ),
            ref,
        )
        assertEquals("example.com", catalog.refForUrl("https://example.com").name)
        assertEquals("example.com", catalog.refForUrl("https://example.com/").name)
    }

    @ParameterizedTest(name = "the name of {0} is {1}")
    @CsvSource(
        "https://h.example/s.json?token=SECRET, s.json",
        "https://h.example/a/b.json?token=SECRET#frag, b.json",
        "https://h.example/s.json#/definitions/x, s.json",
        "https://h.example/dir/?token=SECRET, dir",
        "https://h.example?token=SECRET, h.example",
        "https://h.example#frag, h.example",
        "https://user:pass@h.example/?token=SECRET, h.example",
        "https://user:pass@h.example, h.example",
    )
    fun `the name of a bare ref has neither a query nor a fragment nor credentials`(
        url: String,
        name: String,
    ) {
        assertEquals(name, catalog.refForUrl(url).name)
    }

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource(
        "/p/package.json, package.json",
        "/p/sub/package.json, package.json",
        "/p/.github/workflows/ci.yml, GitHub Workflow",
        "/p/.github/workflows/ci.yaml, GitHub Workflow",
        "/p/.github/dependabot.yml, dependabot-v2.json",
        "/p/action.yml, GitHub Action",
        "/p/docker-compose.yml, docker-compose.yml",
        "/p/docker-compose.override.yaml, docker-compose.yml",
        "/p/compose.yaml, docker-compose.yml",
        "/p/tsconfig.json, tsconfig.json",
        "/p/tsconfig.build.json, tsconfig.json",
        "/p/jsconfig.json, jsconfig.json",
        "/p/Chart.yaml, Helm Chart.yaml",
        "/p/.gitlab-ci.yml, gitlab-ci",
        "/p/mkdocs.yml, mkdocs.yml",
        "/p/.eslintrc.json, .eslintrc",
        "/p/.prettierrc, prettierrc.json",
        "/p/lerna.json, lerna.json",
        "/p/kustomization.yaml, kustomization.yaml",
        "/p/.pre-commit-config.yaml, .pre-commit-config.yml",
        "/p/azure-pipelines.yml, Azure Pipelines",
        "/p/.devcontainer/devcontainer.json, devcontainer.json",
        "/p/deno.json, Deno Config (deno.json)",
        "/p/turbo.json, Turborepo",
        "/p/.circleci/config.yml, CircleCI config.yml",
        "/p/.github/ISSUE_TEMPLATE/bug.yml, GitHub Issue Template forms",
        "/p/.github/ISSUE_TEMPLATE/config.yml, GitHub Issue Template configuration",
        "/p/my.schema.json, JSON Schema Draft 7",
    )
    fun `a file is matched to the first catalog entry whose globs match its path`(
        path: String,
        name: String,
    ) {
        assertEquals(entry(name), catalog.forPath(path))
    }

    @Test
    fun `a file no glob matches has no catalog entry`() {
        assertNull(catalog.forPath("/p/readme.md"))
        assertNull(catalog.forPath("/p/data.json"))
        assertNull(catalog.forPath("/p/.github/workflows/sub/ci.yml"))
    }

    @Test
    fun `every pattern of the catalog compiles and a path never takes seconds to test`() {
        val sets = catalog.catalogEntries().map { GlobSet(it.fileMatch) }
        val start = System.nanoTime()
        repeat(
            20,
        ) { sets.count { it.matches("/home/user/projects/app/src/main/resources/config/deeply/nested/file.yml") } }
        assertTrue((System.nanoTime() - start) / 1_000_000 < 5000)
    }
}
