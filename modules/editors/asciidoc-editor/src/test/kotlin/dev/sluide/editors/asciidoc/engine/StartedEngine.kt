package dev.sluide.editors.asciidoc.engine

import org.asciidoctor.Asciidoctor
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit

/**
 * The one JRuby Asciidoctor of the test JVM. A JRuby runtime takes seconds to start and is not all freed when it shuts
 * down: one per test ran pitest's workers out of memory.
 */
private val sharedAsciidoctor: Asciidoctor by lazy { Asciidoctor.Factory.create() }

/**
 * A real engine, started and ready, that dispatches its callbacks at once. It starts on [sharedAsciidoctor] with its
 * extensions and log handler registered afresh, so that a test sees the registration of the code under test; it
 * ignores `shutdown`. Tests make it in their first conversion, where the start counts as the test's own coverage.
 */
internal fun startedEngine(): AsciidocEngine =
    AsciidocEngine({ fresh(sharedAsciidoctor) }, Runnable::run, { false }).also {
        check(it.awaitReady(within(60))) { "Asciidoctor did not start" }
    }

private fun fresh(shared: Asciidoctor): Asciidoctor {
    shared.unregisterAllExtensions()
    shared.unregisterLogHandler(ConversionLog)
    return Asciidoctor::class.java.cast(
        Proxy.newProxyInstance(
            Asciidoctor::class.java.classLoader,
            arrayOf(Asciidoctor::class.java),
        ) { _, method, args ->
            if (method.name == "shutdown" || method.name == "close") return@newProxyInstance null
            try {
                method.invoke(shared, *(args ?: emptyArray()))
            } catch (e: InvocationTargetException) {
                throw e.targetException
            }
        },
    )
}

/** A cancel check for `awaitReady` that cancels after [seconds], so that an engine that never starts fails a test. */
internal fun within(seconds: Long): () -> Boolean {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
    return { System.nanoTime() > deadline }
}

/** The body of [result] as a jsoup element, for queries. */
internal fun page(result: AsciidocResult): Element = Jsoup.parseBodyFragment(result.body).body()

/** The `data-line` of the one element [query] selects in [result]'s body. */
internal fun lineOf(
    result: AsciidocResult,
    query: String,
): Int? {
    val found = page(result).select(query)
    check(found.size == 1) { "$query selects ${found.size} elements in ${result.body}" }
    return found.single().attr("data-line").toIntOrNull()
}
