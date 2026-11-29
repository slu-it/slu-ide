package dev.sluide.jsonschema

import com.networknt.schema.ExecutionContext
import com.networknt.schema.ValidationLimitExceededException
import dev.sluide.jsonschema.validate.ErrorFilter
import dev.sluide.jsonschema.validate.FindingMapper
import dev.sluide.jsonschema.validate.Ignored
import dev.sluide.jsonschema.validate.PatternRun
import dev.sluide.jsonschema.validate.RawError
import dev.sluide.jsonschema.validate.TreeConverter
import dev.sluide.jsonschema.validate.ValidationLimits
import dev.sluide.jsonyaml.JsonDocument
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
    ): List<SchemaFinding>? = validate(store, ref, doc, cancelled, ValidationLimits())

    internal fun validate(
        store: SchemaStore,
        ref: SchemaRef,
        doc: JsonDocument,
        cancelled: () -> Boolean,
        limits: ValidationLimits,
    ): List<SchemaFinding>? {
        if (cancelled()) return null
        val root = doc.root ?: return emptyList()
        val schema = store.compiler.schema(store, ref) ?: return emptyList()
        val tree = TreeConverter.convert(root)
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
            } catch (_: RuntimeException) {
                // A schema part that is neither in the bundle nor in the cache refuses the whole schema (the library
                // loads parts on first use); only the library call is in the try, so our own bugs are not hidden.
                store.compiler.markBroken(store, ref)
                return emptyList()
            } catch (_: StackOverflowError) {
                return emptyList()
            }
        val errors = ErrorFilter.filter(raw.map(RawError::of), Ignored(tree.unknown, tree.merged))
        val findings = FindingMapper(root).map(errors)
        if (cancelled()) return null
        return findings.sortedWith(compareBy({ it.start }, { it.end })).take(limits.maxFindings)
    }
}
