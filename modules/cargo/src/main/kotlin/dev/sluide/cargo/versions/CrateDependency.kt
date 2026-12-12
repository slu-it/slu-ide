package dev.sluide.cargo.versions

/**
 * A crates.io dependency in a `Cargo.toml`: [crate] is the registry name (`package = "..."` wins over [key]);
 * `[start, end)` are whole-document UTF-16 offsets of the [requirement] text between its quotes.
 */
data class CrateDependency(
    val key: String,
    val crate: String,
    val requirement: String,
    val start: Int,
    val end: Int,
)
