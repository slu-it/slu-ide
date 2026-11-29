package dev.sluide.jsonschema.match

/** The one-shot form of [GlobSet] for tests. */
internal object Globs {
    fun matchesAny(
        patterns: List<String>,
        path: String,
    ): Boolean = GlobSet(patterns).matches(path)
}
