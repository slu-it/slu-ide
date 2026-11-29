package dev.sluide.jsonschema

import dev.sluide.jsonschema.walk.HoverText
import dev.sluide.jsonschema.walk.SchemaIndexes
import dev.sluide.jsonschema.walk.SchemaWalker
import dev.sluide.jsonyaml.JsonDocument

/** Hover documentation from a schema (ADR 0200, "Completion and hover"). */
object SchemaHover {
    /**
     * The Markdown for the key or value at [offset] of [doc] (the innermost member, item or container there), or null
     * when the schema does not describe it. Off the FX thread.
     */
    fun at(
        store: SchemaStore,
        ref: SchemaRef,
        doc: JsonDocument,
        offset: Int,
    ): SchemaDoc? {
        val root = doc.root ?: return null
        val path = HoverText.pathAt(root, offset) ?: return null
        val walker = SchemaWalker(SchemaIndexes.of(store, ref) ?: return null)
        return HoverText.markdown(walker.schemasAt(path, root), path, ref.name)?.let(::SchemaDoc)
    }
}
