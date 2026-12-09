package dev.sluide.editors.asciidoc.engine

import org.asciidoctor.ast.Document
import org.asciidoctor.extension.PreprocessorReader
import org.asciidoctor.extension.Treeprocessor
import org.asciidoctor.log.LogRecord
import org.asciidoctor.log.Severity
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.lang.reflect.Proxy
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

/** The extensions and the log handler live on the one Asciidoctor; only a conversion's own thread may use them. */
class OutsideConversionTest {
    /** A node that answers null to everything: the extensions must refuse before they touch it. */
    private fun <T> nothing(type: Class<T>): T =
        type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, _, _ -> null })

    @ParameterizedTest
    @ValueSource(strings = ["LineMarker", "DiagramMarker"])
    fun `a tree processor refuses to run outside a conversion`(name: String) {
        val processor: Treeprocessor = if (name == "LineMarker") LineMarker() else DiagramMarker()

        val error = assertFailsWith<IllegalStateException> { processor.process(nothing(Document::class.java)) }

        assertEquals("A tree processor outside a conversion", error.message)
    }

    @Test
    fun `the include processor refuses to run outside a conversion`() {
        val error =
            assertFailsWith<IllegalStateException> {
                RootIncludes().process(
                    nothing(Document::class.java),
                    nothing(PreprocessorReader::class.java),
                    "x.adoc",
                    emptyMap(),
                )
            }

        assertEquals("An include outside a conversion: x.adoc", error.message)
    }

    @Test
    fun `a log record outside a conversion does not fail`() {
        ConversionLog.log(LogRecord(Severity.WARN, "stray"))
    }

    @Test
    fun `a conversion's context is gone from its thread afterwards`() {
        val context = ConversionContext(Path.of("root"), Path.of("root/main.adoc"), "text")

        assertSame(context, ConversionContext.runWith(context) { ConversionContext.current() })
        assertNull(ConversionContext.current())
    }
}
