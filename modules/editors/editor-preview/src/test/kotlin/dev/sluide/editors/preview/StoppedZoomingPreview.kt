package dev.sluide.editors.preview

import javafx.scene.web.WebEngine
import java.io.IOException
import java.nio.file.Path

/** A zooming preview whose page cannot be loaded, so that its view is stopped. */
internal object StoppedZoomingPreview : Preview {
    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ): Unit = throw IOException("no server")

    override val zooms get() = true
}
