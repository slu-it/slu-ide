package dev.sluide.editors.asciidoc.engine

import org.asciidoctor.Asciidoctor
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/** A real engine, started and ready, that dispatches its callbacks at once; about a second per start. */
internal fun startedEngine(): AsciidocEngine =
    AsciidocEngine({ Asciidoctor.Factory.create() }, Runnable::run, { false }).also {
        check(it.awaitReady { false }) { "Asciidoctor did not start" }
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
