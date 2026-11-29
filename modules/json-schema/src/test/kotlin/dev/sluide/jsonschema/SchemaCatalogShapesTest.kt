package dev.sluide.jsonschema

import dev.sluide.jsonschema.bundle.Bundle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream

/** The catalog on a small made-up bundle: the shapes of entries and the lookups the real catalog never shows. */
class SchemaCatalogShapesTest {
    private fun schemaRow(
        file: String,
        uris: List<String>,
        names: List<String> = emptyList(),
    ) = """{"file":"$file","sha256":"","bytes":1,"draft":"draft-07","role":"root","source":"s",
        "uris":[${uris.joinToString(
        ",",
    ) { "\"$it\"" }}],"catalogNames":[${names.joinToString(",") { "\"$it\"" }}],"fileMatch":[]}"""

    private val manifest =
        """{"schemas":[
            ${schemaRow("a.json", listOf("https://x.test/a.json"), listOf("Alpha"))},
            ${schemaRow(
            "two.json",
            listOf("https://x.test/two.json", "https://y.test/two.json"),
            listOf("Two A", "Two B", "Gone"),
        )},
            ${schemaRow("bare.json", listOf("https://x.test/some/bare.json"))},
            ${schemaRow("named.json", listOf("https://x.test/named.json"), listOf("Not In Catalog"))},
            ${schemaRow("frag.json", listOf("https://x.test/frag.json"))}
        ],"kubernetes":{"files":[
            {"file":"k1","uri":"urn:sluide:k8s:v1:Zebra","sha256":"","bytes":1,"apiVersion":"v1","kind":"Zebra","draft":"draft-07"},
            {"file":"k3","uri":"urn:sluide:k8s:v1:Mango","sha256":"","bytes":1,"apiVersion":"v1","kind":"Mango","draft":"draft-07"},
            {"file":"k2","uri":"urn:sluide:k8s:apps/v1:Ant","sha256":"","bytes":1,"apiVersion":"apps/v1","kind":"Ant","draft":"draft-07"},
            {"file":"k4","uri":"urn:sluide:k8s:v1:Cat","sha256":"","bytes":1,"apiVersion":"v1","kind":"Cat","draft":"draft-07"}
        ]}}"""

    private val catalogJson =
        """{"schemas":[
          {"name":"Alpha","url":"https://x.test/a.json","description":"The A","fileMatch":["a.json","**/a/*.json"]},
          {"name":"Plain","url":"https://x.test/plain.json"},
          {"name":"Odd","url":"https://x.test/odd.json","description":7,"fileMatch":[]},
          {"name":"Two A","url":"https://other.test/two-a.json","fileMatch":["two.json"]},
          {"name":"Two B","url":"https://y.test/two.json","fileMatch":["two.json"]},
          {"name":"Fragment","url":"https://x.test/frag.json#/definitions/part","fileMatch":["frag.json"]},
          {"name":"Same Url 1","url":"https://z.test/same.json","fileMatch":["same.json"]},
          {"name":"Same Url 2","url":"https://z.test/same.json","fileMatch":["same2.json"]},
          {"name":"Gone","url":"https://x.test/gone.json"},
          {"name":"Pointer","url":"https://x.test/nofile.json#/definitions/part","fileMatch":["pointer.json"]}
        ]}"""

    private val files = mapOf(Bundle.MANIFEST to manifest, Bundle.CATALOG to catalogJson)
    private val catalog = SchemaCatalog(Bundle { files[it]?.let { text -> ByteArrayInputStream(text.toByteArray()) } })

    private fun entry(name: String) = catalog.entries().first { it.name == name }

    @Test
    fun `entries come in catalog order with id, name, url and origin`() {
        assertEquals(
            listOf(
                "Alpha",
                "Plain",
                "Odd",
                "Two A",
                "Two B",
                "Same Url 1",
                "Same Url 2",
                "Gone",
            ),
            catalog.entries().map {
                it.name
            },
        )
        assertEquals(SchemaRef("catalog:Alpha", "Alpha", "https://x.test/a.json", SchemaOrigin.BUNDLED), entry("Alpha"))
        assertEquals(
            SchemaRef("catalog:Plain", "Plain", "https://x.test/plain.json", SchemaOrigin.NOT_AVAILABLE),
            entry("Plain"),
        )
    }

    @Test
    fun `description and file match are read when there and empty or absent when not`() {
        val entries = catalog.catalogEntries().associateBy { it.ref.name }
        assertEquals("The A", entries.getValue("Alpha").description)
        assertEquals(listOf("a.json", "**/a/*.json"), entries.getValue("Alpha").fileMatch)
        assertNull(entries.getValue("Plain").description)
        assertEquals(emptyList<String>(), entries.getValue("Plain").fileMatch)
        assertNull(entries.getValue("Odd").description)
        assertEquals(emptyList<String>(), entries.getValue("Odd").fileMatch)
    }

    @Test
    fun `an entry whose address has a fragment is left out and does not stand for the bundled file`() {
        // frag.json is bundled under its plain address, the catalog entry points into it.
        assertNull(catalog.entries().firstOrNull { it.name == "Fragment" })
        assertNull(catalog.catalogEntries().firstOrNull { it.ref.name == "Fragment" })
        val ref = catalog.refForUrl("https://x.test/frag.json")
        assertEquals(SchemaOrigin.BUNDLED, ref.source)
        assertEquals("https://x.test/frag.json", ref.id)
        assertEquals("frag.json", ref.name)
    }

    @Test
    fun `an address that only a fragment entry points into is not that entry`() {
        assertNull(catalog.entries().firstOrNull { it.name == "Pointer" })
        val ref = catalog.refForUrl("https://x.test/nofile.json")
        assertEquals(
            SchemaRef(
                "https://x.test/nofile.json",
                "nofile.json",
                "https://x.test/nofile.json",
                SchemaOrigin.NOT_AVAILABLE,
            ),
            ref,
        )
    }

    @Test
    fun `a bundled file is the catalog entry that names its address, else the first entry that names it`() {
        // Two A is first in catalogNames but its address is another; Two B has this one.
        assertEquals(entry("Two B").copy(source = SchemaOrigin.BUNDLED), catalog.refForUrl("https://y.test/two.json"))
        // Neither address of Two A / Two B matches this spelling's entry: the first named entry that exists.
        assertEquals(entry("Two A").copy(source = SchemaOrigin.BUNDLED), catalog.refForUrl("https://x.test/two.json"))
        assertEquals(entry("Alpha"), catalog.refForUrl("https://x.test/a.json"))
    }

    @Test
    fun `a bundled file whose catalog names are unknown or missing is a bare bundled ref`() {
        val named = catalog.refForUrl("https://x.test/named.json")
        assertEquals(
            SchemaRef("https://x.test/named.json", "named.json", "https://x.test/named.json", SchemaOrigin.BUNDLED),
            named,
        )
        val bare = catalog.refForUrl("https://x.test/some/bare.json")
        assertEquals(
            SchemaRef(
                "https://x.test/some/bare.json",
                "bare.json",
                "https://x.test/some/bare.json",
                SchemaOrigin.BUNDLED,
            ),
            bare,
        )
    }

    @Test
    fun `an address is looked up in any spelling`() {
        assertEquals(entry("Alpha"), catalog.refForUrl("http://X.test/a.json#frag"))
        assertEquals(entry("Plain"), catalog.refForUrl("https://x.test/plain.json#top"))
        assertEquals(entry("Plain"), catalog.refForUrl("HTTPS://X.TEST/plain.json"))
    }

    @Test
    fun `an address of a catalog entry that is not bundled is that entry, of two with one address the first`() {
        assertEquals(entry("Plain"), catalog.refForUrl("https://x.test/plain.json"))
        assertEquals(entry("Same Url 1"), catalog.refForUrl("https://z.test/same.json"))
        assertEquals(SchemaOrigin.NOT_AVAILABLE, catalog.refForUrl("https://z.test/same.json").source)
    }

    @Test
    fun `an address that is no address becomes a bare ref as it is`() {
        val ref = catalog.refForUrl("urn:example:thing")
        assertEquals(
            SchemaRef("urn:example:thing", "urn:example:thing", "urn:example:thing", SchemaOrigin.NOT_AVAILABLE),
            ref,
        )
    }

    @Test
    fun `a bare ref is named by the last path segment, else by the host`() {
        assertEquals("c.json", catalog.refForUrl("https://h.test/a/b/c.json").name)
        assertEquals("c", catalog.refForUrl("https://h.test/a/b/c/").name)
        assertEquals("h.test", catalog.refForUrl("https://h.test").name)
        assertEquals("h.test", catalog.refForUrl("https://h.test/").name)
        assertEquals("h.test:8443", catalog.refForUrl("https://h.test:8443/").name)
    }

    @Test
    fun `the first entry whose globs match wins and an entry without globs never matches`() {
        assertEquals(entry("Alpha"), catalog.forPath("/p/a.json"))
        assertEquals(entry("Alpha"), catalog.forPath("/p/a/x.json"))
        assertEquals(entry("Two A"), catalog.forPath("/p/two.json"))
        assertNull(catalog.forPath("/p/frag.json"))
        assertNull(catalog.forPath("/p/pointer.json"))
        assertEquals(entry("Same Url 2"), catalog.forPath("/p/same2.json"))
        assertNull(catalog.forPath("/p/plain.json"))
        assertNull(catalog.forPath("/p/odd.json"))
    }

    @Test
    fun `Kubernetes kinds are listed by name and found by apiVersion and kind`() {
        assertEquals(
            listOf("Ant (apps/v1)", "Cat (v1)", "Mango (v1)", "Zebra (v1)"),
            catalog.kubernetesKinds().map { it.name },
        )
        assertEquals(
            SchemaRef("urn:sluide:k8s:apps/v1:Ant", "Ant (apps/v1)", null, SchemaOrigin.BUNDLED),
            catalog.kubernetes("apps/v1", "Ant"),
        )
        assertEquals("Zebra (v1)", catalog.kubernetes("v1", "Zebra")?.name)
        assertNull(catalog.kubernetes("v1", "Ant"))
        assertNull(catalog.kubernetes("apps/v1", "Zebra"))
    }
}
