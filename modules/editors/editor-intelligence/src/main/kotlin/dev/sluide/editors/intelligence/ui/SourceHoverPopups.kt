package dev.sluide.editors.intelligence.ui

import dev.sluide.editors.core.ExtensibleCodeEditor

/** Where a section of a source editor's hover goes: the diagnostics' first, then the hover source's. */
internal enum class SourceHoverSection { DIAGNOSTICS, SOURCE }

/**
 * The hover popup of each editor no language server serves (ADR 0196, ADR 0145 amendment): one per editor, shared by
 * its diagnostics source and its hover source, asking their providers in [SourceHoverSection] order whichever attached
 * first. The popup is attached with the [HoverFeature] of the first provider added and closed with the last one's
 * handle. FX thread.
 */
internal object SourceHoverPopups {
    /** One provider of a popup; told apart by identity. */
    private class Section(
        val section: SourceHoverSection,
        val provider: HoverProvider,
    )

    /** The popup of one editor and its sections in the order added. */
    private class Popup {
        val sections = mutableListOf<Section>()
        lateinit var handle: HoverAttachment

        fun providers(): List<HoverProvider> = sections.sortedBy { it.section }.map { it.provider }
    }

    private val popups = HashMap<ExtensibleCodeEditor, Popup>()

    /** Adds [provider] to [editor]'s hover in [section] until the handle is closed. */
    fun add(
        editor: ExtensibleCodeEditor,
        section: SourceHoverSection,
        hover: HoverFeature,
        provider: HoverProvider,
    ): AutoCloseable {
        val popup =
            popups.getOrPut(editor) {
                Popup().also { made -> made.handle = hover.attach(editor, made::providers) }
            }
        val added = Section(section, provider)
        popup.sections += added
        return AutoCloseable {
            if (popup.sections.remove(added) && popup.sections.isEmpty()) {
                popups.remove(editor)
                popup.handle.close()
            }
        }
    }

    /** [editor]'s popup asks its providers again for the offset asked last, if any ([HoverModel.refresh]). */
    fun refresh(editor: ExtensibleCodeEditor) {
        popups[editor]?.let { it.handle.refresh() }
    }

    /** The editors that have a popup now, for tests. */
    val editorCount: Int get() = popups.size
}
