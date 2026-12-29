package dev.sluide.editors.preview

/**
 * How a [PreviewFileView] starts: in the preview's default mode, or, opened [sourceOnly] for someone other than the
 * user (`FileViewer.openSourceOnly`, ADR 0220), in Source with its rendering [held] until the user first shows the
 * preview (Split or Preview), so that nothing the file references is loaded before.
 */
internal class PreviewStart(
    sourceOnly: Boolean,
    defaultMode: PreviewMode,
) {
    /** The mode the view starts in. */
    val mode: PreviewMode = if (sourceOnly) PreviewMode.SOURCE else defaultMode

    /** Whether the view must render nothing yet. */
    var held: Boolean = sourceOnly
        private set

    /** Ends the hold if [shown] is the first mode that shows the preview; returns whether it did. */
    fun release(shown: PreviewMode): Boolean = (held && shown != PreviewMode.SOURCE).also { if (it) held = false }
}
