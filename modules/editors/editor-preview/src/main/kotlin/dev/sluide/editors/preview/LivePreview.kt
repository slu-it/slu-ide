package dev.sluide.editors.preview

import javafx.beans.property.BooleanProperty
import javafx.beans.property.SimpleBooleanProperty

/**
 * Whether previews follow the editor's unsaved text (ADR 0209): one user-wide switch, on by default, like Soft Wrap
 * (ADR 0130). A [PreviewFileView] binds to [enabled] once a host's window has this service
 * ([dev.sluide.editors.core.FileViewHost.windowService]); without one it keeps a switch of its own, off. Kept in memory
 * only for now. FX thread.
 */
class LivePreview {
    /** Whether previews follow the editor's text; FX thread only. */
    val enabled: BooleanProperty = SimpleBooleanProperty(this, "enabled", true)
}
