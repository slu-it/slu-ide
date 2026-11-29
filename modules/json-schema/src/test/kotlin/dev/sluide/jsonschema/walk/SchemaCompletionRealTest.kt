package dev.sluide.jsonschema.walk

import dev.sluide.jsonschema.SchemaCompletion
import dev.sluide.jsonschema.SchemaItem
import dev.sluide.jsonschema.SchemaRef
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Completion on the bundled schemas, as the editors use them. */
class SchemaCompletionRealTest {
    private fun items(
        ref: SchemaRef,
        marked: String,
        yaml: Boolean,
    ): List<SchemaItem> {
        val spot = FakeSchemas.spot(marked, yaml)
        return SchemaCompletion.items(FakeSchemas.real, ref, spot.doc, spot.place, yaml)
    }

    private fun assertHasAll(
        expected: List<String>,
        list: List<SchemaItem>,
    ) = assertTrue(list.map { it.label }.containsAll(expected), "missing ${expected - list.map { it.label }.toSet()}")

    @Test
    fun `package json offers its keys with the default of type and the enum values`() {
        val ref = FakeSchemas.bundled("package.json")
        val keys = items(ref, "{\n  ‸\n}", false)
        assertHasAll(listOf("name", "version", "scripts", "dependencies", "type", "engines"), keys)
        val type = keys.first { it.label == "type" }
        assertEquals("\"type\": \"commonjs\"", type.insert)
        assertEquals("enum", type.detail)
        assertTrue(type.doc!!.startsWith("When set to \"module\""))
        val values = items(ref, "{\"type\": ‸}", false)
        assertEquals(listOf("commonjs", "module"), values.map { it.label })
        assertEquals(listOf("\"commonjs\"", "\"module\""), values.map { it.insert })
    }

    @Test
    fun `package json offers the keys below dependencies and engines`() {
        val ref = FakeSchemas.bundled("package.json")
        assertHasAll(listOf("node", "runtime"), items(ref, "{\"engines\": {‸}}", false))
        assertEquals(emptyList<SchemaItem>(), items(ref, "{\"dependencies\": {‸}}", false))
    }

    @Test
    fun `a GitHub workflow offers job keys, the event words of on and keys of a step`() {
        val ref = FakeSchemas.bundled("GitHub Workflow")
        assertHasAll(listOf("name", "on", "jobs", "env", "permissions"), items(ref, "‸", true))
        assertHasAll(listOf("runs-on", "steps", "needs", "strategy", "env"), items(ref, "jobs:\n  build:\n    ‸", true))
        assertHasAll(listOf("push", "pull_request", "workflow_dispatch"), items(ref, "on: [pu‸", true))
        assertHasAll(listOf("push", "pull_request"), items(ref, "on:\n  - ‸", true))
        assertHasAll(listOf("uses", "run", "with", "name"), items(ref, "jobs:\n  b:\n    steps:\n      - ru‸", true))
        assertHasAll(listOf("push", "pull_request"), items(ref, "on:\n  ‸", true))
    }

    @Test
    fun `a GitHub workflow offers the values of permissions`() {
        val ref = FakeSchemas.bundled("GitHub Workflow")
        assertHasAll(listOf("read-all", "write-all"), items(ref, "permissions: ‸", true))
    }

    @Test
    fun `docker compose offers the keys of a service`() {
        val ref = FakeSchemas.bundled("docker-compose.yml")
        assertHasAll(listOf("services", "volumes", "networks", "name"), items(ref, "‸", true))
        val service = items(ref, "services:\n  web:\n    ‸", true)
        assertHasAll(listOf("image", "build", "ports", "environment", "depends_on", "command"), service)
        assertEquals("image: ", service.first { it.label == "image" }.insert)
        assertEquals("ports:\n      - ", service.first { it.label == "ports" }.insert)
    }

    @Test
    fun `a Kubernetes Deployment offers the keys of a container`() {
        val ref = FakeSchemas.kind("apps/v1", "Deployment")
        assertHasAll(listOf("apiVersion", "kind", "metadata", "spec"), items(ref, "‸", true))
        val container =
            items(ref, "spec:\n  template:\n    spec:\n      containers:\n        - na‸", true)
        assertHasAll(listOf("name", "image", "ports", "env", "resources"), container)
        val second =
            items(ref, "spec:\n  template:\n    spec:\n      containers:\n        - name: web\n          ‸", true)
        assertHasAll(listOf("image"), second)
        assertTrue(second.none { it.label == "name" })
    }
}
