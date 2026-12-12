package dev.sluide.cargo.versions

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.intelligence.SourceDiagnostic
import dev.sluide.editors.intelligence.SourceFix
import dev.sluide.editors.intelligence.SourceSeverity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.nio.file.Path

class CrateHintsSourceTest {
    private val cache = CrateVersionCache()
    private val file = Path.of("Cargo.toml")

    private fun fixture(crate: String): IndexAnswer {
        val bytes = javaClass.getResourceAsStream("/crates-index/$crate")!!.readAllBytes()
        return CratesIndex {
            IndexResponse(
                200,
                ByteArrayInputStream(bytes),
            )
        }.versions(listOf(crate)) { false }.getValue(crate)
    }

    private fun analyze(
        text: String,
        cancelled: () -> Boolean = { false },
    ) = CrateHintsSource(cache).analyze(file, text, cancelled)

    private val itoaManifest = "[dependencies]\nitoa = \"0.4\"\n"

    @Test
    fun `an empty cache gives nothing`() {
        assertEquals(emptyList<SourceDiagnostic>(), analyze(itoaManifest))
    }

    @Test
    fun `cached versions give an information mark on the requirement with the fix that keeps the quotes`() {
        cache.put(mapOf("itoa" to fixture("itoa")))
        val start = itoaManifest.indexOf("0.4")

        assertEquals(
            listOf(
                SourceDiagnostic(
                    start,
                    start + 3,
                    SourceSeverity.INFORMATION,
                    "Newer version 1.0.19 available (0.4.8 is the newest that matches \"0.4\")",
                    fixes = listOf(SourceFix("Update to 1.0.19", listOf(OffsetEdit(start, start + 3, "1.0")))),
                ),
            ),
            analyze(itoaManifest),
        )
    }

    @Test
    fun `a requirement that cannot keep its form gets the mark without a fix`() {
        cache.put(mapOf("itoa" to fixture("itoa")))
        val text = "[dependencies]\nitoa = \"<0.5\"\n"

        val marks = analyze(text)

        assertEquals(1, marks.size)
        assertEquals(emptyList<SourceFix>(), marks.single().fixes)
    }

    @Test
    fun `entries with path, git or workspace give nothing`() {
        cache.put(mapOf("itoa" to fixture("itoa")))
        val text =
            "[dependencies]\n" +
                "itoa = { path = \"../itoa\", version = \"0.4\" }\n" +
                "itoa2 = { package = \"itoa\", git = \"https://x/y\", version = \"0.4\" }\n" +
                "itoa3 = { package = \"itoa\", workspace = true }\n"
        assertEquals(emptyList<SourceDiagnostic>(), analyze(text))
    }

    @Test
    fun `not found and failed crates give nothing`() {
        cache.put(
            mapOf("itoa" to IndexAnswer.Unknown, "serde" to IndexAnswer.Failed("Could not reach index.crates.io")),
        )
        assertEquals(emptyList<SourceDiagnostic>(), analyze("[dependencies]\nitoa = \"0.4\"\nserde = \"0.1\"\n"))
    }

    @Test
    fun `the package key names the crate`() {
        cache.put(mapOf("itoa" to fixture("itoa")))
        val text = "[dependencies]\nfast = { package = \"itoa\", version = \"0.4\" }\n"

        val marks = analyze(text)

        assertEquals(1, marks.size)
        assertEquals(text.indexOf("0.4"), marks.single().start)
    }

    @Test
    fun `a requirement that matches the newest version gives nothing`() {
        cache.put(mapOf("itoa" to fixture("itoa")))
        assertEquals(emptyList<SourceDiagnostic>(), analyze("[dependencies]\nitoa = \"1\"\n"))
    }

    @Test
    fun `cancelled from the start returns early`() {
        cache.put(mapOf("itoa" to fixture("itoa")))
        assertTrue(analyze(itoaManifest, cancelled = { true }).isEmpty())
    }
}
