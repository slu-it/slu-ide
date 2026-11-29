package dev.sluide.jsonschema

import com.networknt.schema.ExecutionContext
import com.networknt.schema.InvalidSchemaException
import com.networknt.schema.SchemaException
import com.networknt.schema.ValidationLimitExceededException
import dev.sluide.jsonschema.validate.ErrorFilter
import dev.sluide.jsonschema.validate.FindingMapper
import dev.sluide.jsonschema.validate.Ignored
import dev.sluide.jsonschema.validate.PatternRun
import dev.sluide.jsonschema.validate.RawError
import dev.sluide.jsonschema.validate.TreeConverter
import dev.sluide.jsonschema.validate.ValidationLimits
import dev.sluide.jsonyaml.JsonDocument
import java.io.FileNotFoundException
import java.util.Locale

/** Validates a document against a schema (ADR 0200). */
object SchemaValidation {
    /**
     * The findings of [doc] (a document of [text]) against the schema [ref] of [store], or null when [cancelled]
     * says so (asked before the work, after the tree is built and after the check: the library has no hook inside,
     * its step budget bounds how long one check can run). Empty when the schema is not available, cannot be loaded or
     * is too much for the limits. Off the FX thread.
     */
    fun validate(
        store: SchemaStore,
        ref: SchemaRef,
        doc: JsonDocument,
        text: String,
        cancelled: () -> Boolean,
    ): List<SchemaFinding>? = validate(store, ref, doc, text, false, cancelled)

    /**
     * As above, for a document of [yaml] text or not: only YAML has the `<<` merge key, so only there an object with
     * one is not asked for the keys the merge may bring.
     */
    fun validate(
        store: SchemaStore,
        ref: SchemaRef,
        doc: JsonDocument,
        text: String,
        yaml: Boolean,
        cancelled: () -> Boolean,
    ): List<SchemaFinding>? = validate(store, ref, doc, cancelled, ValidationLimits(), yaml)

    internal fun validate(
        store: SchemaStore,
        ref: SchemaRef,
        doc: JsonDocument,
        cancelled: () -> Boolean,
        limits: ValidationLimits,
        yaml: Boolean = false,
    ): List<SchemaFinding>? {
        if (cancelled()) return null
        val root = doc.root ?: return emptyList()
        val compiled = store.compiler.compiled(store, ref) ?: return emptyList()
        val schema = compiled.usable ?: return emptyList()
        val tree = TreeConverter.convert(root, mergeKeys = yaml)
        if (cancelled()) return null
        val raw =
            try {
                PatternRun.around(PatternRun(cancelled, limits.patternBudgetMillis)) {
                    schema.validate(tree.node) { context: ExecutionContext ->
                        context.executionConfig { config ->
                            config
                                .locale(Locale.ENGLISH)
                                .maxEvaluationDepth(limits.maxDepth)
                                .maxEvaluationSteps(limits.maxSteps)
                        }
                    }
                }
            } catch (_: ValidationLimitExceededException) {
                // The text is too much for the budget; the schema is fine for the next one.
                return emptyList()
            } catch (failure: SchemaException) {
                // A schema part that is neither in the bundle nor in the cache, or a reference to nowhere, refuses
                // the whole schema (the library loads parts on first use): that entry is broken until a download or
                // an edit makes a new one. Any other failure is ours to see.
                if (!refusesSchema(failure)) throw failure
                compiled.markBroken()
                return emptyList()
            } catch (_: StackOverflowError) {
                return emptyList()
            }
        val errors = ErrorFilter.filter(raw.map(RawError::of), Ignored(tree.unknown, tree.merged))
        val findings = FindingMapper(root).map(errors)
        if (cancelled()) return null
        return findings.sortedWith(compareBy({ it.start }, { it.end })).take(limits.maxFindings)
    }

    /**
     * Whether the library failed because of the schema, not of us: a part of it is nowhere (its loader found no text
     * for it) or it is invalid (a reference to nowhere inside it).
     */
    internal fun refusesSchema(failure: SchemaException): Boolean =
        failure is InvalidSchemaException || failure.cause is FileNotFoundException
}
