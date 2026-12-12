package dev.sluide.editors.rust

/**
 * rust-analyzer's settings for [command], the same in `initializationOptions` and in every configuration answer
 * (rust-analyzer reads its settings only from those two): `cargo check` and clippy build in `target/rust-analyzer`, so
 * that they never wait for the user's own build; [RustCheckCommand.OFF] turns the check on save off.
 */
internal fun rustAnalyzerOptions(command: RustCheckCommand): Map<String, Any> =
    when (command) {
        RustCheckCommand.OFF -> mapOf(CARGO to TARGET_DIR, "checkOnSave" to false)
        else -> mapOf(CARGO to TARGET_DIR, "checkOnSave" to true, "check" to mapOf("command" to command.stored))
    }

private const val CARGO = "cargo"
private val TARGET_DIR = mapOf("targetDir" to true)
