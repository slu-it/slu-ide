package dev.sluide.cargo.versions

import java.util.concurrent.ConcurrentHashMap

/** The index answers a window keeps after a check, by crate name. */
class CrateVersionCache {
    private val answers = ConcurrentHashMap<String, IndexAnswer>()

    /** Remembers [answers], replacing earlier ones of the same crates. */
    fun put(answers: Map<String, IndexAnswer>) {
        this.answers.putAll(answers)
    }

    /** The remembered answer for [crate], or null when none was fetched. */
    fun get(crate: String): IndexAnswer? = answers[crate]

    /** Forgets every answer. */
    fun clear() {
        answers.clear()
    }
}
