package dev.sluide.jsonschema.validate

/**
 * What one validation may cost. [maxSteps] bounds the library's work (it has no cancel hook, so this is also how long
 * a cancel can wait): a 5 MB text of plain objects needs a few million steps, so the default keeps a wide margin and
 * still ends a hostile schema in seconds. [maxDepth] is the library's evaluation depth, which counts every schema level
 * between two nested values (a recursive schema costs two per nesting level): the 200 levels of nesting we accept in
 * a text (as the tree builders do) fit with room for the schema's own levels, and a loop of `$ref`s stops here long
 * before the stack is gone.
 */
internal data class ValidationLimits(
    val maxSteps: Long = 50_000_000,
    val maxDepth: Int = 1000,
    val maxFindings: Int = 1000,
    val patternBudgetMillis: Long = 1000,
)
