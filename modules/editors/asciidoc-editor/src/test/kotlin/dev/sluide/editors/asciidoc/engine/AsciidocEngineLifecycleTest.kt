package dev.sluide.editors.asciidoc.engine

import org.asciidoctor.Asciidoctor
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.lang.reflect.Proxy
import java.nio.file.Path
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AsciidocEngineLifecycleTest {
    @TempDir
    lateinit var dir: Path

    /** Records what the engine hands to the FX thread and runs it at once. */
    private val dispatched = Collections.synchronizedList(mutableListOf<Runnable>())

    private fun engine(
        factory: () -> Asciidoctor,
        onFxThread: () -> Boolean = { false },
    ) = AsciidocEngine(
        factory,
        { dispatched += it.also(Runnable::run) },
        onFxThread,
    )

    @Test
    fun `starts once on the daemon thread asciidoctor-start`() {
        val threads = Collections.synchronizedList(mutableListOf<Thread>())
        val engine = engine({ stubAsciidoctor().also { threads += Thread.currentThread() } })

        engine.start()
        engine.start()

        assertTrue(engine.awaitReady { false })
        engine.start()
        assertEquals(1, threads.size)
        assertEquals("asciidoctor-start", threads.single().name)
        assertTrue(threads.single().isDaemon)
        assertTrue(engine.ready)
    }

    @Test
    fun `convert throws EngineNotReady before the engine is ready`() {
        val release = CountDownLatch(1)
        val engine = engine({ release.await().let { stubAsciidoctor() } })

        assertFailsWith<EngineNotReady> { engine.convert("text", dir.resolve("a.adoc"), dir) }
        engine.start()
        assertFailsWith<EngineNotReady> { engine.convert("text", dir.resolve("a.adoc"), dir) }
        assertFalse(engine.ready)
        release.countDown()
    }

    @Test
    fun `whenReady runs a callback from before and one from after the start once each on the FX thread`() {
        val release = CountDownLatch(1)
        val engine = engine({ release.await().let { stubAsciidoctor() } })
        val before = AtomicInteger()
        val after = AtomicInteger()

        engine.whenReady { before.incrementAndGet() }
        engine.start()
        assertEquals(0, before.get())
        release.countDown()
        assertTrue(engine.awaitReady { false })
        awaitTrue { before.get() == 1 }
        engine.whenReady { after.incrementAndGet() }

        assertEquals(1, before.get())
        assertEquals(1, after.get())
        assertEquals(2, dispatched.size)
    }

    @Test
    fun `awaitReady gives false once cancelled while the engine starts`() {
        val release = CountDownLatch(1)
        val engine = engine({ release.await().let { stubAsciidoctor() } })
        val asked = AtomicInteger()

        val ready = engine.awaitReady { asked.incrementAndGet() >= 3 }

        assertFalse(ready)
        assertEquals(3, asked.get())
        release.countDown()
    }

    @Test
    fun `convert refuses the FX thread`() {
        val engine = engine({ stubAsciidoctor() }, onFxThread = { true })
        assertTrue(engine.awaitReady { false })

        val error = assertFailsWith<IllegalStateException> { engine.convert("text", dir.resolve("a.adoc"), dir) }

        assertEquals("AsciiDoc is converted off the FX thread", error.message)
    }

    @Test
    fun `a failed start makes convert throw with the cause and still runs the callbacks`() {
        val cause = IllegalStateException("no JRuby")
        val engine = engine({ throw cause })
        val called = AtomicInteger()
        engine.whenReady { called.incrementAndGet() }

        assertFalse(engine.awaitReady { false })

        awaitTrue { called.get() == 1 }
        assertFalse(engine.ready)
        val error = assertFailsWith<IllegalStateException> { engine.convert("text", dir.resolve("a.adoc"), dir) }
        assertSame(cause, error.cause)
        engine.whenReady { called.incrementAndGet() }
        assertEquals(2, called.get())
    }

    @Test
    fun `close shuts Asciidoctor down and later conversions throw`() {
        val shutdowns = AtomicInteger()
        val engine = engine({ stubAsciidoctor(onShutdown = { shutdowns.incrementAndGet() }) })
        assertTrue(engine.awaitReady { false })

        engine.close()

        assertEquals(1, shutdowns.get())
        assertFalse(engine.ready)
        assertFalse(engine.awaitReady { false })
        assertFailsWith<IllegalStateException> { engine.convert("text", dir.resolve("a.adoc"), dir) }
    }

    @Test
    fun `close during the start shuts the new instance down`() {
        val release = CountDownLatch(1)
        val shutdowns = CountDownLatch(1)
        val engine = engine({ release.await().let { stubAsciidoctor(onShutdown = shutdowns::countDown) } })
        engine.start()

        engine.close()
        release.countDown()

        assertTrue(shutdowns.await(10, TimeUnit.SECONDS))
        assertFalse(engine.ready)
    }

    private fun awaitTrue(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "condition not met within 10 s" }
            Thread.sleep(5)
        }
    }
}

/**
 * An [Asciidoctor] whose every method returns null, a stub of the same kind for interface results (the extension
 * registry) and runs [onShutdown] on `shutdown`: the lifecycle never converts, so it needs no JRuby.
 */
internal fun stubAsciidoctor(onShutdown: () -> Unit = {}): Asciidoctor = stub(Asciidoctor::class.java, onShutdown)

private fun <T> stub(
    type: Class<T>,
    onShutdown: () -> Unit,
): T =
    type.cast(
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, _ ->
            when {
                method.name == "shutdown" -> onShutdown()
                method.name == "hashCode" -> System.identityHashCode(proxy)
                method.name == "toString" -> "stub ${type.simpleName}"
                method.returnType.isInterface -> stub(method.returnType, onShutdown)
                else -> null
            }
        },
    )
