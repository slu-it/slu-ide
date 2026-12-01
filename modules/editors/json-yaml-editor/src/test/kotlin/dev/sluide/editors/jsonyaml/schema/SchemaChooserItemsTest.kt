package dev.sluide.editors.jsonyaml.schema

import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaOrigin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The rows of the schema chooser: groups, order, what shows as downloaded, what is left out. */
class SchemaChooserItemsTest {
    private val catalog = SchemaCatalog()
    private val bundled = catalog.entries().filter { it.source == SchemaOrigin.BUNDLED }
    private val others = catalog.entries().filter { it.source == SchemaOrigin.NOT_AVAILABLE }

    @Test
    fun `the bundled entries come first, then the Kubernetes kinds, each sorted by name ignoring case`() {
        val items = schemaChooserItems(catalog) { false }

        val bundledRows = items.filter { it.detail == "bundled" }
        val kinds = items.filter { it.detail == "Kubernetes" }
        assertEquals(bundled.map { it.name }.sortedBy { it.lowercase() }, bundledRows.map { it.ref.name })
        assertEquals(catalog.kubernetesKinds().map { it.name }.sortedBy { it.lowercase() }, kinds.map { it.ref.name })
        assertEquals(bundledRows + kinds, items, "no other rows, the groups in this order")
        assertTrue(bundledRows.all { it.ref.source == SchemaOrigin.BUNDLED })
    }

    @Test
    fun `a catalog entry that is not here is left out until it is downloaded, then it shows as downloaded`() {
        val remote = others.first()
        val hidden = schemaChooserItems(catalog) { false }
        assertTrue(hidden.none { it.ref.id == remote.id })

        val shown = schemaChooserItems(catalog) { it.id == remote.id }
        val row = shown.single { it.ref.id == remote.id }
        assertEquals("downloaded", row.detail)
        assertEquals(SchemaOrigin.DOWNLOADED, row.ref.source)
        assertEquals(remote.name, row.choice.label)
        assertEquals("downloaded", row.choice.detail)
        val names = shown.filter { it.detail != "Kubernetes" }.map { it.ref.name }
        assertEquals(names.sortedBy { it.lowercase() }, names, "downloaded ones sort in with the bundled")
    }

    @Test
    fun `a bundled entry is not asked about availability`() {
        val asked = mutableListOf<String>()
        schemaChooserItems(catalog) { ref -> asked.add(ref.id).let { false } }

        assertTrue(asked.none { id -> bundled.any { it.id == id } }, "bundled entries are readable by definition")
    }

    @Test
    fun `no entry whose address points into a file is offered, even when it counts as available`() {
        val items = schemaChooserItems(catalog) { true }

        assertTrue(
            items.none {
                it.ref.url
                    ?.substringAfter('#', "")
                    ?.isNotEmpty() == true
            },
        )
        assertTrue(
            items.none { it.ref.name in listOf("Ansible Tasks File", "Ansible Playbook", "app-definition.yaml") },
        )
    }
}
