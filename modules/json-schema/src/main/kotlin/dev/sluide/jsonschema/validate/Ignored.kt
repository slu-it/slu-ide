package dev.sluide.jsonschema.validate

/**
 * The places of a document the schema cannot be held against: [unknown] are the places of YAML aliases and unreadable
 * numbers (a null stands for them), [merged] are the objects with a `<<` merge key, whose merged keys are not
 * expanded. Errors there are not mistakes: an alias may be anything, and a merge may bring the required keys; the
 * merge key itself is no unknown key.
 */
internal class Ignored(
    val unknown: Set<List<String>>,
    val merged: Set<List<String>>,
) {
    /** Whether [error] is one we cannot hold against the document. */
    fun ignores(error: RawError): Boolean =
        atOrBelowUnknown(error.loc) ||
            (error.keyword == "required" && error.loc in merged) ||
            (error.keyword in RawError.UNKNOWN_KEYS && error.property == MERGE_KEY)

    private fun atOrBelowUnknown(loc: List<String>): Boolean =
        unknown.isNotEmpty() && (0..loc.size).any { loc.subList(0, it) in unknown }

    companion object {
        const val MERGE_KEY = "<<"
        val NONE = Ignored(emptySet(), emptySet())
    }
}
