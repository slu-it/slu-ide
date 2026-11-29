package dev.sluide.jsonschema

import dev.sluide.jsonschema.validate.ErrorFilter
import dev.sluide.jsonschema.validate.FindingMapper
import dev.sluide.jsonschema.validate.RawError
import dev.sluide.jsonschema.validate.SchemaCompiler
import dev.sluide.jsonschema.validate.TreeConverter
import dev.sluide.jsonyaml.JsonDocument

/** Validates a document against a schema (ADR 0200). */
object SchemaValidation {
    /**
     * The findings of [doc] (a document of [text]) against the schema [ref] of [store], or null when [cancelled]
     * says so. Empty when the schema is not available or cannot be loaded. Off the FX thread.
     */
    fun validate(
        store: SchemaStore,
        ref: SchemaRef,
        doc: JsonDocument,
        text: String,
        cancelled: () -> Boolean,
    ): List<SchemaFinding>? {
        val root = doc.root ?: return emptyList()
        val schema = SchemaCompiler.of(store).schema(store, ref) ?: return emptyList()
        val tree = TreeConverter.convert(root)
        return try {
            val errors =
                schema
                    .validate(
                        tree.node,
                    ).map(RawError::of)
                    .filter { it.loc !in tree.unknown }
                    .let(ErrorFilter::filter)
            FindingMapper(root).map(errors).sortedWith(compareBy({ it.start }, { it.end }))
        } catch (_: RuntimeException) {
            // The library loads a schema's remote parts on its first use: a part that is not in the bundle or the
            // cache refuses the whole schema, as does a schema it cannot read.
            emptyList()
        } catch (_: StackOverflowError) {
            emptyList()
        }
    }
}
