package dev.sluide.editors.jsonyaml.sources

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.intelligence.SourceRange
import dev.sluide.editors.intelligence.SourceRenameResult
import dev.sluide.editors.intelligence.SourceSymbol
import dev.sluide.editors.intelligence.SymbolSource
import dev.sluide.editors.jsonyaml.schema.SCHEMA_TEXT_LIMIT
import dev.sluide.jsonyaml.YamlAliasRef
import dev.sluide.jsonyaml.YamlAnchor
import dev.sluide.jsonyaml.YamlAnchorIndex
import dev.sluide.jsonyaml.YamlAnchors
import java.nio.file.Path

/**
 * The index of the last text asked about, so the questions of one snapshot (Shortcut+hover asks on every mouse move)
 * index it once. One entry, safe to call from any thread; a cancelled index is not kept.
 */
internal class YamlAnchorIndexCache(
    private val indexer: (String, () -> Boolean) -> YamlAnchorIndex? = YamlAnchors::index,
) {
    private class Entry(
        val text: String,
        val index: YamlAnchorIndex,
    )

    @Volatile
    private var last: Entry? = null

    fun get(
        text: String,
        cancelled: () -> Boolean,
    ): YamlAnchorIndex? {
        last?.let { if (it.text == text) return it.index }
        val index = indexer(text, cancelled) ?: return null
        last = Entry(text, index)
        return index
    }
}

/**
 * YAML anchors and aliases as symbols (ADR 0201): Go to Definition, Find Usages, occurrences and Rename over
 * [YamlAnchors]. The binding rule (nearest preceding definition in the same document) is the index's.
 */
internal class YamlAnchorSymbols(
    private val indexes: YamlAnchorIndexCache = YamlAnchorIndexCache(),
) : SymbolSource {
    override fun symbolAt(
        file: Path,
        text: String,
        offset: Int,
        cancelled: () -> Boolean,
    ): SourceSymbol? {
        if (text.length > SCHEMA_TEXT_LIMIT) return null
        val index = indexes.get(text, cancelled) ?: return null
        index.aliasAt(offset)?.let { return aliasSymbol(index, index.aliases[it]) }
        val anchor = index.anchorAt(offset) ?: return null
        val range = range(index.anchors[anchor])
        return SourceSymbol(index.anchors[anchor].name, range, range, usageRanges(index, anchor), true)
    }

    private fun aliasSymbol(
        index: YamlAnchorIndex,
        alias: YamlAliasRef,
    ): SourceSymbol {
        val bound = alias.anchor
        val name = SourceRange(alias.nameStart, alias.nameEnd)
        if (bound != null) {
            return SourceSymbol(alias.name, name, range(index.anchors[bound]), usageRanges(index, bound), true)
        }
        val others =
            index.aliases
                .filter { it.anchor == null && it.name == alias.name && it.document == alias.document && it !== alias }
                .map { SourceRange(it.nameStart, it.nameEnd) }
        return SourceSymbol(alias.name, name, null, others, false)
    }

    private fun range(anchor: YamlAnchor) = SourceRange(anchor.nameStart, anchor.nameEnd)

    private fun usageRanges(
        index: YamlAnchorIndex,
        anchor: Int,
    ) = index.usagesOf(anchor).map { SourceRange(it.nameStart, it.nameEnd) }

    override fun nameError(name: String): String? = YamlAnchors.nameError(name)

    override fun rename(
        file: Path,
        text: String,
        symbol: SourceSymbol,
        newName: String,
    ): SourceRenameResult {
        val index = indexes.get(text) { false } ?: return SourceRenameResult.Refused("No anchor found.")
        if (!index.complete) {
            return SourceRenameResult.Refused("Fix the syntax error first; the file may have more aliases after it.")
        }
        YamlAnchors.nameError(newName)?.let { return SourceRenameResult.Refused(it) }
        val at = symbol.nameRange.start
        val anchor =
            index.anchorAt(at) ?: index.aliasAt(at)?.let { index.aliases[it].anchor }
                ?: return SourceRenameResult.Refused("No anchor found.")
        val document = index.anchors[anchor].document
        if (index.anchors.any { it.document == document && it.name == newName }) {
            return SourceRenameResult.Refused("&$newName already exists in this document.")
        }
        // An alias of that name with an anchor would have been refused above, so this one is without an anchor; only
        // one after the renamed anchor would bind to it.
        val from = index.anchors[anchor].nameStart
        index.aliases.firstOrNull { it.document == document && it.name == newName && it.nameStart > from }?.let {
            return SourceRenameResult.Refused(
                "*$newName is used in this document without an anchor; renaming to $newName would bind it.",
            )
        }
        // The anchor comes before its aliases and the aliases are in text order: the edits are too.
        val spans = listOf(range(index.anchors[anchor])) + usageRanges(index, anchor)
        return SourceRenameResult.Edits(spans.map { OffsetEdit(it.start, it.end, newName) })
    }
}
