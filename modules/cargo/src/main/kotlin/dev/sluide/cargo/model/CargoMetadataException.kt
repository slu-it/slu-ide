package dev.sluide.cargo.model

/** `cargo metadata`'s output cannot be used; the [message] says why, for the user. */
class CargoMetadataException(
    override val message: String,
) : Exception(message)
