package dev.sluide.jsonschema.bundle

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream

/** The manifest reader and the address lookups of [Bundle]. */
class BundleTest {
    private val manifest =
        """
        {"format":1,
         "schemas":[
           {"file":"schemas/a.json","sha256":"aa","bytes":11,"draft":"draft-07","declared":"x","role":"root","source":"src-a",
            "uris":["https://one.test/a.json","https://TWO.test/a.json","not a uri"],
            "catalogNames":["Alpha","Beta"],"fileMatch":["a.json","**/b.json"]},
           {"file":"schemas/m.json","sha256":"bb","bytes":22,"draft":"2020-12","declared":null,"role":"meta","source":"src-m",
            "uris":["https://json-schema.org/draft/2020-12/schema"],"catalogNames":[],"fileMatch":[]}
         ],
         "kubernetes":{"version":"v1","files":[
           {"file":"kubernetes/pod-v1.json","uri":"urn:sluide:k8s:v1:Pod","sha256":"cc","bytes":33,"apiVersion":"v1",
            "kind":"Pod","declared":"http://json-schema.org/schema#","draft":"draft-07","source":"src-k"}
         ]}}
        """.trimIndent()

    private val files =
        mapOf(
            Bundle.MANIFEST to manifest,
            "schemas/a.json" to """{"title":"A"}""",
            "schemas/m.json" to """{"title":"M"}""",
            "kubernetes/pod-v1.json" to """{"title":"Pod"}""",
        )

    private val bundle = Bundle { path -> files[path]?.let { ByteArrayInputStream(it.toByteArray()) } }

    @Test
    fun `every field of a schema row is read`() {
        val a = bundle.schemas[0]
        assertEquals("schemas/a.json", a.file)
        assertEquals("aa", a.sha256)
        assertEquals(11L, a.bytes)
        assertEquals("draft-07", a.draft)
        assertEquals(listOf("https://one.test/a.json", "https://TWO.test/a.json", "not a uri"), a.uris)
        assertEquals(listOf("Alpha", "Beta"), a.catalogNames)
        assertEquals(listOf("a.json", "**/b.json"), a.fileMatch)
        assertEquals("root", a.role)
        assertEquals("src-a", a.source)
        val m = bundle.schemas[1]
        assertEquals("schemas/m.json", m.file)
        assertEquals(22L, m.bytes)
        assertEquals("2020-12", m.draft)
        assertEquals(emptyList<String>(), m.catalogNames)
        assertEquals(emptyList<String>(), m.fileMatch)
        assertEquals("meta", m.role)
        assertEquals(2, bundle.schemas.size)
    }

    @Test
    fun `every field of a Kubernetes row is read`() {
        val pod = bundle.kubernetes.single()
        assertEquals("kubernetes/pod-v1.json", pod.file)
        assertEquals("urn:sluide:k8s:v1:Pod", pod.uri)
        assertEquals("cc", pod.sha256)
        assertEquals(33L, pod.bytes)
        assertEquals("v1", pod.apiVersion)
        assertEquals("Pod", pod.kind)
        assertEquals("draft-07", pod.draft)
    }

    @Test
    fun `a schema is found by any spelling that normalizes alike`() {
        assertEquals("schemas/a.json", bundle.schemaFor("https://one.test/a.json")?.file)
        assertEquals("schemas/a.json", bundle.schemaFor("http://ONE.test/a.json#frag")?.file)
        assertEquals("schemas/a.json", bundle.schemaFor("https://two.test/a.json")?.file)
        assertEquals("schemas/m.json", bundle.schemaFor("http://json-schema.org/draft/2020-12/schema#")?.file)
        assertNull(bundle.schemaFor("https://one.test/other.json"))
        assertNull(bundle.schemaFor("not a uri"))
        assertNull(bundle.schemaFor(""))
    }

    @Test
    fun `a Kubernetes kind is found by its apiVersion and kind`() {
        assertEquals("Pod", bundle.kubernetesFor("v1", "Pod")?.kind)
        assertNull(bundle.kubernetesFor("v1", "Service"))
        assertNull(bundle.kubernetesFor("apps/v1", "Pod"))
        assertEquals("urn:sluide:k8s:apps/v1:Deployment", Bundle.kubernetesUri("apps/v1", "Deployment"))
    }

    @Test
    fun `the bundle holds what it lists and nothing else`() {
        assertTrue(bundle.holds("https://one.test/a.json"))
        assertTrue(bundle.holds("urn:sluide:k8s:v1:Pod"))
        assertFalse(bundle.holds("https://one.test/other.json"))
        assertFalse(bundle.holds("urn:sluide:k8s:v1:Service"))
        assertFalse(bundle.holds("nothing"))
    }

    @Test
    fun `the text of a schema or a kind comes from its file`() {
        assertEquals("""{"title":"A"}""", bundle.textFor("https://TWO.test/a.json"))
        assertEquals("""{"title":"Pod"}""", bundle.textFor("urn:sluide:k8s:v1:Pod"))
        assertNull(bundle.textFor("https://one.test/other.json"))
        assertNull(bundle.textFor("urn:sluide:k8s:v1:Service"))
    }

    @Test
    fun `a listed file that is missing has no text`() {
        val without =
            Bundle { path ->
                (files - "schemas/a.json")[path]?.let { ByteArrayInputStream(it.toByteArray()) }
            }
        assertNull(without.textFor("https://one.test/a.json"))
        assertNull(without.read("schemas/a.json"))
        assertEquals("""{"title":"M"}""", without.read("schemas/m.json")?.decodeToString())
    }

    @Test
    fun `the first of two schemas with the same address keeps it`() {
        val twice =
            """
            {"schemas":[
              {"file":"1","sha256":"","bytes":1,"draft":"d","role":"root","source":"s","uris":["https://x.test/a"],"catalogNames":[],"fileMatch":[]},
              {"file":"2","sha256":"","bytes":1,"draft":"d","role":"root","source":"s","uris":["https://x.test/a"],"catalogNames":[],"fileMatch":[]}
            ],"kubernetes":{"files":[]}}
            """.trimIndent()
        val both = Bundle { if (it == Bundle.MANIFEST) ByteArrayInputStream(twice.toByteArray()) else null }
        assertEquals("1", both.schemaFor("https://x.test/a")?.file)
    }

    @Test
    fun `the default bundle is the one in the resources`() {
        assertTrue(Bundle.default.schemas.size > 50)
        assertTrue(Bundle.default.read(Bundle.CATALOG)!!.size > 100_000)
        assertNull(Bundle.default.read("nothing-here.json"))
    }
}
