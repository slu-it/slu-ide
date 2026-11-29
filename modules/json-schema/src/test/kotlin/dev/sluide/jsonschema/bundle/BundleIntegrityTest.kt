package dev.sluide.jsonschema.bundle

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.security.MessageDigest

/** The bundle in the app's resources is what its manifest says, and closed under `$ref`. */
class BundleIntegrityTest {
    @Test
    fun `every file of the real bundle has the sha256 and size of its manifest row`() {
        val bundle = Bundle.default
        val checked = bundle.schemas.size + bundle.kubernetes.size
        assertTrue(checked > 80, "the manifest lists $checked files")
        assertEquals(emptyList<String>(), BundleIntegrity.problems(bundle))
    }

    @Test
    fun `the real bundle lists the schemas the editors need under every spelling of their address`() {
        val bundle = Bundle.default
        listOf(
            "https://json.schemastore.org/package.json",
            "https://www.schemastore.org/package.json",
            "https://json.schemastore.org/github-workflow.json",
            "https://www.schemastore.org/tsconfig.json",
            "https://raw.githubusercontent.com/compose-spec/compose-go/master/schema/compose-spec.json",
            "https://gitlab.com/gitlab-org/gitlab-foss/-/raw/master/app/assets/javascripts/editor/schema/ci.json",
            "https://json.schemastore.org/package",
            "https://www.schemastore.org/package",
            "https://json.schemastore.org/prettierrc",
            "https://www.schemastore.org/github-workflow",
            "https://raw.githubusercontent.com/SchemaStore/schemastore/master/src/schemas/json/package.json",
            "https://raw.githubusercontent.com/SchemaStore/schemastore/master/src/schemas/json/tsconfig.json",
            "http://json-schema.org/draft-07/schema#",
            "https://json-schema.org/draft/2020-12/schema",
        ).forEach { assertTrue(bundle.schemaFor(it) != null, "no bundled schema answers to $it") }
        assertEquals("Deployment", bundle.kubernetesFor("apps/v1", "Deployment")?.kind)
        assertEquals("draft-07", bundle.kubernetesFor("apps/v1", "Deployment")?.draft)
        assertEquals(null, bundle.kubernetesFor("apps/v1", "Nope"))
    }

    private fun sha(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            "%02x".format(it)
        }

    private fun fakeBundle(
        files: Map<String, String>,
        manifestFiles: List<Triple<String, String, Long>>,
        uris: List<String>,
    ): Bundle {
        val rows =
            manifestFiles.zip(uris).joinToString(",") { (file, uri) ->
                """{"file":"${file.first}","sha256":"${file.second}","bytes":${file.third},"draft":"draft-07",
                    "uris":["$uri"],"catalogNames":[],"fileMatch":[],"role":"root","source":"s"}"""
            }
        val manifest = """{"schemas":[$rows],"kubernetes":{"files":[]}}"""
        val all = files + (Bundle.MANIFEST to manifest)
        return Bundle { path -> all[path]?.let { ByteArrayInputStream(it.toByteArray()) } }
    }

    private fun row(
        path: String,
        text: String,
    ) = Triple(path, sha(text.toByteArray()), text.toByteArray().size.toLong())

    @Test
    fun `a clean small bundle has no problems`() {
        val a =
            """{"${'$'}id":"https://x.test/a.json","properties":""" +
                """{"b":{"${'$'}ref":"b.json"},"c":{"${'$'}ref":"#/definitions/c"}}}"""
        val b = """{"type":"string"}"""
        val bundle =
            fakeBundle(
                mapOf("a.json" to a, "b.json" to b),
                listOf(row("a.json", a), row("b.json", b)),
                listOf("https://x.test/a.json", "https://x.test/b.json"),
            )
        assertEquals(emptyList<String>(), BundleIntegrity.problems(bundle))
    }

    @Test
    fun `a changed file is reported with its name`() {
        val a = """{"type":"string"}"""
        val bundle =
            fakeBundle(
                mapOf("a.json" to """{"type":"number"}"""),
                listOf(row("a.json", a)),
                listOf("https://x.test/a.json"),
            )
        val problems = BundleIntegrity.problems(bundle)
        assertEquals(listOf("a.json has another sha256 than the manifest"), problems)
    }

    @Test
    fun `a file of the wrong size is reported even with the right hash`() {
        val a = """{"type":"string"}"""
        val (path, hash, size) = row("a.json", a)
        val bundle = fakeBundle(mapOf(path to a), listOf(Triple(path, hash, size + 1)), listOf("https://x.test/a.json"))
        val problems = BundleIntegrity.problems(bundle)
        assertEquals(listOf("a.json has size 17, the manifest says 18"), problems)
    }

    @Test
    fun `a missing file is reported`() {
        val a = """{"type":"string"}"""
        val bundle = fakeBundle(emptyMap(), listOf(row("a.json", a)), listOf("https://x.test/a.json"))
        val problems = BundleIntegrity.problems(bundle)
        assertEquals(listOf("a.json is missing"), problems)
    }

    @Test
    fun `a ref to a file outside the bundle is reported, whatever its spelling`() {
        val a =
            """{"${'$'}id":"https://x.test/a.json","allOf":[{"${'$'}ref":"https://other.test/z.json#/x"},""" +
                """{"${'$'}ref":"http://x.test/a.json"},{"${'$'}ref":"missing.json"}]}"""
        val bundle = fakeBundle(mapOf("a.json" to a), listOf(row("a.json", a)), listOf("https://x.test/a.json"))
        val problems = BundleIntegrity.problems(bundle)
        assertEquals(
            listOf(
                "a.json has a ref to https://other.test/z.json, which is not in the bundle",
                "a.json has a ref to https://x.test/missing.json, which is not in the bundle",
            ),
            problems,
        )
    }

    @Test
    fun `refs inside an enum, a default or an example are values, not refs`() {
        val a =
            """{"${'$'}id":"https://x.test/a.json","default":{"${'$'}ref":"nowhere.json"},""" +
                """"examples":[{"${'$'}ref":"n2.json"}],""" +
                """"enum":[{"${'$'}ref":"n3.json"}],"const":{"${'$'}ref":"n4.json"},"example":{"${'$'}ref":"n5.json"}}"""
        val bundle = fakeBundle(mapOf("a.json" to a), listOf(row("a.json", a)), listOf("https://x.test/a.json"))
        assertEquals(emptyList<String>(), BundleIntegrity.problems(bundle))
    }

    @Test
    fun `a nested id makes its own address local`() {
        val a =
            """{"${'$'}id":"https://x.test/a.json","${'$'}defs":{"d":{"${'$'}id":"https://x.test/d.json"}},""" +
                """"properties":{"p":{"${'$'}ref":"https://x.test/d.json"}}}"""
        val bundle = fakeBundle(mapOf("a.json" to a), listOf(row("a.json", a)), listOf("https://x.test/a.json"))
        assertEquals(emptyList<String>(), BundleIntegrity.problems(bundle))
    }

    @Test
    fun `a file that is not JSON is reported`() {
        val a = "{not json"
        val bundle = fakeBundle(mapOf("a.json" to a), listOf(row("a.json", a)), listOf("https://x.test/a.json"))
        val problems = BundleIntegrity.problems(bundle)
        assertEquals(listOf("a.json is not JSON"), problems)
    }

    @Test
    fun `a Kubernetes file is checked against its row too`() {
        val pod = """{"type":"object"}"""
        val row =
            """{"file":"k/pod.json","uri":"urn:sluide:k8s:v1:Pod","sha256":"${sha(
                pod.toByteArray(),
            )}","bytes":${pod.length},""" +
                """"apiVersion":"v1","kind":"Pod","draft":"draft-07"}"""
        val manifest = """{"schemas":[],"kubernetes":{"files":[$row]}}"""

        fun bundle(content: String?) =
            Bundle { path ->
                when (path) {
                    Bundle.MANIFEST -> ByteArrayInputStream(manifest.toByteArray())
                    "k/pod.json" -> content?.let { ByteArrayInputStream(it.toByteArray()) }
                    else -> null
                }
            }

        assertEquals(emptyList<String>(), BundleIntegrity.problems(bundle(pod)))
        assertEquals(
            listOf("k/pod.json has another sha256 than the manifest"),
            BundleIntegrity.problems(bundle("""{"type":"string"}""")),
        )
        assertEquals(listOf("k/pod.json is missing"), BundleIntegrity.problems(bundle(null)))
    }
}
