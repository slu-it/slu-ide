package dev.sluide.editors.preview

import javafx.scene.Node
import javafx.scene.layout.BorderPane

/** The view's outer pane around [center], with the style of the preview views. */
internal fun previewViewPane(center: Node): BorderPane =
    BorderPane(center).apply {
        styleClass += "preview-view"
        stylesheets +=
            checkNotNull(
                PreviewFileView::class.java.getResource("/dev/sluide/editors/preview/preview-view.css"),
            ).toExternalForm()
    }
