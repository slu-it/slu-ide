package dev.sluide.jsonschema.store

/** What one download may cost (ADR 0200); the defaults are the rule, tests pass smaller values. */
internal data class DownloadLimits(
    val timeoutMillis: Long = 10_000,
    val maxBytes: Long = 5L * 1024 * 1024,
    val maxFiles: Int = 50,
)
