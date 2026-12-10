package dev.sluide.editors.asciidoc.engine

import org.asciidoctor.Asciidoctor
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.lang.reflect.Proxy
import java.net.URLClassLoader
import java.nio.file.Path
import java.util.Collections
import java.util.concurrent.CompletableFuture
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
        pollMillis: Long = 100,
    ) = AsciidocEngine(
        factory,
        { dispatched += it.also(Runnable::run) },
        onFxThread,
        pollMillis,
    )

    @Test
    fun `starts once on the daemon thread asciidoctor-start`() {
        val threads = Collections.synchronizedList(mutableListOf<Thread>())
        val engine = engine({ stubAsciidoctor().also { threads += Thread.currentThread() } })

        engine.start()
        engine.start()

        assertTrue(engine.awaitReady(within(10)))
        engine.start()
        assertEquals(1, threads.size)
        assertEquals("asciidoctor-start", threads.single().name)
        assertTrue(threads.single().isDaemon)
        assertTrue(engine.ready)
    }

    @Test
    fun `the start thread loads with the module's class loader, not its starter's`() {
        val loaders = Collections.synchronizedList(mutableListOf<ClassLoader?>())
        val engine = engine({ stubAsciidoctor().also { loaders += Thread.currentThread().contextClassLoader } })
        val starter = Thread(engine::start).apply { contextClassLoader = URLClassLoader(arrayOf(), null) }

        starter.start()
        starter.join()

        assertTrue(engine.awaitReady(within(10)))
        assertSame(AsciidocEngine::class.java.classLoader, loaders.single())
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
    fun `whenReady starts the engine`() {
        val called = AtomicInteger()
        val engine = engine({ stubAsciidoctor() })

        engine.whenReady { called.incrementAndGet() }

        awaitTrue { called.get() == 1 }
        assertTrue(engine.ready)
    }

    @Test
    fun `a callback whose dispatch fails does not cost the others theirs`() {
        val release = CountDownLatch(1)
        val ran = Collections.synchronizedList(mutableListOf<String>())
        val engine =
            AsciidocEngine({ release.await().let { stubAsciidoctor() } }, { callback ->
                // The FX toolkit refuses one callback (it has exited, say).
                if (ran.isEmpty()) ran += "refused" else callback.run()
                if (ran.size == 1) throw IllegalStateException("Toolkit has exited")
            }, { false })
        engine.whenReady { ran += "first" }
        engine.whenReady { ran += "second" }
        engine.start()

        release.countDown()

        awaitTrue { "second" in ran }
        assertEquals(listOf("refused", "second"), ran.toList())
    }

    @Test
    fun `a registration that fails shuts the new instance down and counts as a failed start`() {
        val shutdowns = AtomicInteger()
        val engine =
            engine({
                stubAsciidoctor(onShutdown = { shutdowns.incrementAndGet() }, onRegister = { error("no registry") })
            })

        assertFalse(engine.awaitReady(within(10)))

        assertEquals(1, shutdowns.get())
        val error = assertFailsWith<IllegalStateException> { engine.convert("text", dir.resolve("a.adoc"), dir) }
        assertEquals("no registry", error.cause?.message)
    }

    @Test
    fun `awaitReady interrupted gives false and keeps the interrupt`() {
        val release = CountDownLatch(1)
        val engine = engine({ release.await().let { stubAsciidoctor() } }, pollMillis = 60_000)
        val asked = AtomicInteger()
        val outcome = CompletableFuture<Pair<Boolean, Boolean>>()
        val waiter =
            Thread {
                val ready = engine.awaitReady { asked.incrementAndGet() < 0 }
                outcome.complete(ready to Thread.currentThread().isInterrupted)
            }
        waiter.start()
        awaitTrue { asked.get() > 0 }

        waiter.interrupt()

        assertEquals(false to true, outcome.get(10, TimeUnit.SECONDS))
        release.countDown()
    }

    @Test
    fun `awaitReady refuses the FX thread`() {
        val engine = engine({ stubAsciidoctor() }, onFxThread = { true })

        val error = assertFailsWith<IllegalStateException> { engine.awaitReady(within(10)) }

        assertEquals("AsciiDoc is converted off the FX thread", error.message)
    }

    @Test
    fun `whenReady runs a callback from before and one from after the start once each on the FX thread`() {
        val release = CountDownLatch(1)
        val engine = engine({ release.await().let { stubAsciidoctor() } })
        val before = AtomicInteger()
        val after = AtomicInteger()

        engine.whenReady { before.incrementAndGet() }
        assertEquals(0, before.get())
        release.countDown()
        assertTrue(engine.awaitReady(within(10)))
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
    fun `awaitReady sleeps until the start ends and wakes then`() {
        val release = CountDownLatch(1)
        val engine = engine({ release.await().let { stubAsciidoctor() } }, pollMillis = 60_000)
        val asked = AtomicInteger()
        val ready = CompletableFuture.supplyAsync { engine.awaitReady { asked.incrementAndGet() < 0 } }
        awaitTrue { asked.get() > 0 }

        release.countDown()

        assertTrue(ready.get(10, TimeUnit.SECONDS))
        assertTrue(asked.get() < 10, "asked ${asked.get()} times")
    }

    @Test
    fun `close wakes awaitReady at once`() {
        val release = CountDownLatch(1)
        val engine = engine({ release.await().let { stubAsciidoctor() } }, pollMillis = 60_000)
        val asked = AtomicInteger()
        val ready = CompletableFuture.supplyAsync { engine.awaitReady { asked.incrementAndGet() < 0 } }
        awaitTrue { asked.get() > 0 }

        engine.close()

        assertFalse(ready.get(10, TimeUnit.SECONDS))
        release.countDown()
    }

    @Test
    fun `convert refuses the FX thread`() {
        var onFxThread = false
        val engine = engine({ stubAsciidoctor() }, onFxThread = { onFxThread })
        assertTrue(engine.awaitReady(within(10)))
        onFxThread = true

        val error = assertFailsWith<IllegalStateException> { engine.convert("text", dir.resolve("a.adoc"), dir) }

        assertEquals("AsciiDoc is converted off the FX thread", error.message)
    }

    @Test
    fun `a failed start makes convert throw with the cause and still runs the callbacks`() {
        val cause = IllegalStateException("no JRuby")
        val engine = engine({ throw cause })
        val called = AtomicInteger()
        engine.whenReady { called.incrementAndGet() }

        assertFalse(engine.awaitReady(within(10)))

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
        assertTrue(engine.awaitReady(within(10)))

        engine.close()

        assertEquals(1, shutdowns.get())
        assertFalse(engine.ready)
        assertFalse(engine.awaitReady(within(10)))
        val error = assertFailsWith<IllegalStateException> { engine.convert("text", dir.resolve("a.adoc"), dir) }
        assertEquals("The AsciiDoc engine is closed", error.message)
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

    @Test
    fun `after close, start and whenReady build nothing and call nothing back`() {
        val created = CountDownLatch(1)
        val engine = engine({ created.countDown().let { stubAsciidoctor() } })
        val called = AtomicInteger()
        engine.close()

        engine.start()
        engine.whenReady { called.incrementAndGet() }

        // No signal tells that a start never comes: a second is far more than the stub factory needs.
        assertFalse(created.await(1, TimeUnit.SECONDS))
        assertEquals(0, called.get())
    }

    @Test
    fun `whenReady after close of a ready engine never calls back`() {
        val engine = engine({ stubAsciidoctor() })
        assertTrue(engine.awaitReady(within(10)))
        engine.close()
        val called = AtomicInteger()

        engine.whenReady { called.incrementAndGet() }

        assertEquals(0, called.get())
        assertEquals(0, dispatched.size)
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
 * registry, a loaded document), runs [onShutdown] on `shutdown`, [onLoad] on `load` and [onRegister] when the
 * extension registry is asked for: the lifecycle never converts, so it needs no JRuby.
 */
internal fun stubAsciidoctor(
    onShutdown: () -> Unit = {},
    onLoad: () -> Unit = {},
    onRegister: () -> Unit = {},
): Asciidoctor =
    stub(
        Asciidoctor::class.java,
        mapOf(
            "shutdown" to onShutdown,
            "load" to onLoad,
            "javaExtensionRegistry" to onRegister,
        ),
    )

/** A stub of [type] that runs the action [on] names for a method before it answers. */
private fun <T> stub(
    type: Class<T>,
    on: Map<String, () -> Unit>,
): T =
    type.cast(
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, _ ->
            on[method.name]?.invoke()
            when {
                method.name == "hashCode" -> System.identityHashCode(proxy)
                method.name == "toString" -> "stub ${type.simpleName}"
                method.returnType.isInterface -> stub(method.returnType, on)
                else -> null
            }
        },
    )
