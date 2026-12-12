package dev.sluide.editors.rust

import dev.sluide.servertools.ServerPathSetting
import dev.sluide.settings.SettingsStore
import org.springframework.stereotype.Component

private const val ANALYZER_PATH_KEY = "rust.analyzer.path"

/**
 * The Rust settings: the rust-analyzer executable the user chose (`rust.analyzer.path`, an absolute path; empty:
 * Thoreau's download), see [ServerPathSetting].
 */
@Component
class RustSettings(
    store: SettingsStore,
) : ServerPathSetting(store, ANALYZER_PATH_KEY)
