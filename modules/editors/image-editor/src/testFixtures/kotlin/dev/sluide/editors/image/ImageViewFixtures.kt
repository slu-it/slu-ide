package dev.sluide.editors.image

import dev.sluide.editors.core.FileView
import dev.sluide.editors.preview.ZoomControls
import javafx.scene.web.WebView

/** The zoom controls of the view an [ImageFileViewer] opened, for the zoom tests of other modules. */
val FileView.imageZoom: ZoomControls get() = (this as ImageFileView).zoom

/** The web view of the view an [ImageFileViewer] opened, for the zoom tests of other modules. */
val FileView.imageWebView: WebView get() = (this as ImageFileView).webView
