package dev.sluide.editors.markdown

import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.FenceSessions

/**
 * The fence renderers for viewers and renderers under test: none, so that every fence is code. A test of fences uses a
 * fake renderer (`FakeFenceRenderer`, [AssetFences]).
 */
internal object TestFences {
    val registry: FenceRenderers = FenceRenderers(emptyList())

    /** A view's sessions of the [registry] that never render again. */
    fun sessions(): FenceSessions = registry.sessions({}, Runnable::run)
}
