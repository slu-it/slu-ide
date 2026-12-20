package dev.sluide.editors.intelligence

import dev.sluide.editors.intelligence.binding.BindingFeature
import dev.sluide.editors.intelligence.binding.DocumentBinding
import dev.sluide.testsupport.LogCapture
import javafx.collections.FXCollections
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Binding features other modules add for one server's bindings ([CodeIntelligence.addBindingFeature]). */
class AddedBindingFeaturesTest {
    @TempDir
    lateinit var folder: Path

    private lateinit var fx: FxServers

    @AfterEach
    fun close() = fx.close()

    /** The attaches and closes of a feature, by the bound file's name, in order. */
    private class CountingFeature : BindingFeature {
        val attached = mutableListOf<String>()
        val closed = mutableListOf<String>()

        override fun attach(binding: DocumentBinding): AutoCloseable {
            val name = binding.file.fileName.toString()
            attached += name
            return AutoCloseable { closed += name }
        }
    }

    private fun intelligence(builtIn: List<BindingFeature> = emptyList()): CodeIntelligence {
        fx = FxServers(folder, PySpec())
        return fx.onFx { CodeIntelligence(fx.servers, FXCollections.observableSet()) { builtIn } }
    }

    private fun editor(name: String) = FakeCodeEditor(folder.resolve(name), "x = 1")

    @Test
    fun `an added feature attaches to the bindings of its spec now and later, until its handle closes`() {
        val intelligence = intelligence()
        fx.onFx { intelligence.extend(editor("a.py")) }
        val feature = CountingFeature()
        val other = CountingFeature()

        val handle = fx.onFx { intelligence.addBindingFeature("python", feature) }
        fx.onFx { intelligence.addBindingFeature("rust-analyzer", other) }
        assertEquals(listOf("a.py"), fx.onFx { feature.attached.toList() })

        fx.onFx { intelligence.extend(editor("b.py")) }
        assertEquals(listOf("a.py", "b.py"), fx.onFx { feature.attached.toList() })
        assertEquals(emptyList(), fx.onFx { other.attached.toList() }, "no binding of rust-analyzer")

        fx.onFx { handle.close() }
        assertEquals(listOf("a.py", "b.py"), fx.onFx { feature.closed.sorted() })
        fx.onFx { intelligence.extend(editor("c.py")) }
        assertEquals(listOf("a.py", "b.py"), fx.onFx { feature.attached.toList() }, "closed: no new binding gets it")
    }

    @Test
    fun `an added feature's handle closes with its binding, and closing the feature afterwards closes nothing twice`() {
        val intelligence = intelligence()
        val feature = CountingFeature()
        val handle = fx.onFx { intelligence.addBindingFeature("python", feature) }
        val a = fx.onFx { intelligence.extend(editor("a.py")) }
        fx.onFx { intelligence.extend(editor("b.py")) }

        fx.onFx { a?.close() }
        assertEquals(listOf("a.py"), fx.onFx { feature.closed.toList() })

        fx.onFx { handle.close() }
        assertEquals(listOf("a.py", "b.py"), fx.onFx { feature.closed.toList() })
    }

    @Test
    fun `a feature added after a binding closed does not attach to it`() {
        val intelligence = intelligence()
        val a = fx.onFx { intelligence.extend(editor("a.py")) }
        fx.onFx { intelligence.extend(editor("b.py")) }
        fx.onFx { a?.close() }
        val feature = CountingFeature()

        fx.onFx { intelligence.addBindingFeature("python", feature) }

        assertEquals(listOf("b.py"), fx.onFx { feature.attached.toList() })
    }

    @Test
    fun `a feature that attaches nothing, and one of another server, close without an error`() {
        val intelligence = intelligence()
        val nothing = BindingFeature { null }
        val other = CountingFeature()
        // The package's logger: AddedFeatures' own and the binding's, which logs what a feature's handle throws.
        val log =
            LogCapture(BINDING_LOGS).use { capture ->
                val first = fx.onFx { intelligence.addBindingFeature("python", nothing) }
                val second = fx.onFx { intelligence.addBindingFeature("rust-analyzer", other) }
                val a = fx.onFx { intelligence.extend(editor("a.py")) }
                fx.onFx { second.close() }
                fx.onFx { a?.close() }
                fx.onFx { first.close() }
                capture.messages()
            }

        assertEquals(emptyList(), log)
    }

    @Test
    fun `a feature that fails to attach or to close is logged, and the others still attach and close`() {
        val intelligence = intelligence()
        val failing =
            object : BindingFeature {
                var fails = false

                override fun attach(binding: DocumentBinding): AutoCloseable {
                    if (fails) error("cannot attach")
                    return AutoCloseable { error("cannot close") }
                }
            }
        val feature = CountingFeature()
        val log =
            LogCapture(ADDED_FEATURES_LOG).use { capture ->
                fx.onFx { intelligence.addBindingFeature("python", failing) }
                fx.onFx { intelligence.addBindingFeature("python", feature) }
                val a = fx.onFx { intelligence.extend(editor("a.py")) }
                failing.fails = true
                fx.onFx { intelligence.extend(editor("b.py")) }
                fx.onFx { a?.close() }
                capture.messages()
            }

        assertEquals(listOf("a.py", "b.py"), fx.onFx { feature.attached.toList() })
        assertEquals(listOf("a.py"), fx.onFx { feature.closed.toList() })
        assertEquals(2, log.size, "$log")
        assertTrue(log.any { "failed to attach" in it && "b.py" in it }, "$log")
        assertTrue(log.any { "Could not close" in it && "a.py" in it }, "$log")
    }

    @Test
    fun `added features attach after the built-in ones and close before them`() {
        val order = mutableListOf<String>()

        fun logging(name: String) =
            BindingFeature {
                order += "attach $name"
                AutoCloseable { order += "close $name" }
            }
        val intelligence = intelligence(listOf(logging("built-in")))
        fx.onFx { intelligence.addBindingFeature("python", logging("added")) }

        val a = fx.onFx { intelligence.extend(editor("a.py")) }
        fx.onFx { a?.close() }

        assertEquals(
            listOf("attach built-in", "attach added", "close added", "close built-in"),
            fx.onFx { order.toList() },
        )
    }

    private companion object {
        const val BINDING_LOGS = "dev.sluide.editors.intelligence.binding"
        const val ADDED_FEATURES_LOG = "$BINDING_LOGS.AddedFeatures"
    }
}
