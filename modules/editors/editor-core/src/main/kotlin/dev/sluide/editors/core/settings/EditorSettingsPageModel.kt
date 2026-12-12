package dev.sluide.editors.core.settings

import dev.sluide.librarycode.LibraryCodeSettings
import javafx.beans.property.BooleanProperty
import javafx.beans.property.SimpleBooleanProperty

/** The Editor page: a draft of "Open library code read-only", applied to [settings] by [apply]. FX thread. */
internal class EditorSettingsPageModel(
    private val settings: LibraryCodeSettings,
) {
    /** The draft of [LibraryCodeSettings.readOnly]. */
    val libraryReadOnly: BooleanProperty = SimpleBooleanProperty()

    init {
        load()
    }

    /** Shows the stored value, dropping the draft. */
    fun load() = libraryReadOnly.set(settings.readOnly.get())

    /** Makes the draft the setting; it applies at once to the open tabs. */
    fun apply() = settings.readOnly.set(libraryReadOnly.get())

    companion object {
        /** The explanation below the check box. */
        const val EXPLANATION =
            "Library code is code you install rather than write: files in virtual environments (folders with " +
                "pyvenv.cfg), in site-packages and dist-packages, in __pypackages__, the Python standard library " +
                "and ty's typeshed stubs. Changes there are lost on the next install. Java library classes that " +
                "Go to Definition opens as copies in Thoreau's cache are library code too; changes to a copy " +
                "never reach the library. Cargo's dependency sources (registry crates and git checkouts; a change " +
                "there affects every project that uses the crate) and the Rust standard library sources (builds " +
                "use the prebuilt library, not these) are library code too. Edit Anyway in a tab unlocks it."
    }
}
