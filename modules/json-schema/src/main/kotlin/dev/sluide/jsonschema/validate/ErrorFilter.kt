package dev.sluide.jsonschema.validate

/**
 * Takes the noise out of the library's errors by exact rules (ADR 0200, "Validation"):
 *
 * 1. `oneOf`/`anyOf`: the library reports the head error and the errors of every branch. Per head, the branch that
 *    got furthest stays: the one whose deepest error is at the deepest instance location (an unknown key counts one
 *    step below its object), then the one with the fewest errors. Its errors replace the head's. When the best two
 *    are equal on both counts, no branch is clearly best: the branch errors go and the head stays, worded "Does not
 *    match any of the allowed forms". A head without branch errors (more than one branch matched) stays as it is.
 *    Heads inside a branch are judged first, so a branch is compared on what is left of it.
 * 2. `unevaluatedProperties`/`unevaluatedItems` errors are dropped for an object or array that has an error somewhere
 *    below it: the failing sibling made the library forget which keys it had evaluated.
 * 3. An error repeats nothing: one per instance location, keyword and key.
 */
internal object ErrorFilter {
    private val BRANCHING = setOf("oneOf", "anyOf")
    private val UNEVALUATED = setOf("unevaluatedProperties", "unevaluatedItems")

    // How instanceSteps reads a step of an evaluation path: keyword and name, one step into the instance.
    private val NAMED_CHILD = setOf("properties", "patternProperties")

    // Keyword with an optional index after it, one step into the instance.
    private val INDEXED_CHILD = setOf("items", "prefixItems", "contains", "additionalItems")

    // Keyword alone, one step into the instance.
    private val ONE_CHILD = setOf("additionalProperties", "unevaluatedProperties", "unevaluatedItems")

    // Keyword and name or number, no step into the instance.
    private val SAME_INSTANCE =
        setOf("allOf", "anyOf", "oneOf", "dependencies", "dependentSchemas", "definitions", "\$defs")

    // Steps of an evaluation path that name something, so a `oneOf` after them is a name and no keyword.
    private val NAME_MAPS =
        setOf("properties", "patternProperties", "definitions", "\$defs", "dependentSchemas", "dependencies")

    fun filter(errors: List<RawError>): List<RawError> = dedupe(dropUnevaluated(prune(errors)))

    // One application of a `oneOf`/`anyOf` at the instance [loc]: [head] is the index of the library's own error for it
    // (`oneOf` has one, `anyOf` none), the branches map a branch number to the indexes of its errors.
    private class Group(
        val head: Int?,
        val eval: List<String>,
        val loc: List<String>,
    ) {
        val branches = sortedMapOf<Int, MutableList<Int>>()
    }

    internal fun prune(errors: List<RawError>): List<RawError> {
        val groups = HashMap<Pair<List<String>, List<String>>, Group>()
        for ((index, error) in errors.withIndex()) {
            if (error.keyword in BRANCHING) {
                groups[error.eval to error.loc] = Group(index, error.eval, error.loc)
            }
        }
        for ((index, error) in errors.withIndex()) {
            for (position in error.eval.indices) {
                val branch = branchAt(error.eval, position) ?: continue
                val group = groupOf(groups, error, position) ?: continue
                group.branches.getOrPut(branch) { mutableListOf() } += index
            }
        }
        val gone = BooleanArray(errors.size)
        val summaries = mutableListOf<RawError>()
        val summarised = HashSet<Int>()
        for (group in groups.values.sortedByDescending { it.eval.size }) {
            val live =
                group.branches
                    .values
                    .map { members -> members.filter { !gone[it] } }
                    .filter { it.isNotEmpty() }
            if (live.isEmpty()) continue
            val best = clearlyBest(live.map { branch -> branch.map { errors[it] } })
            for ((number, members) in live.withIndex()) {
                if (number != best) members.forEach { gone[it] = true }
            }
            when {
                best != null -> group.head?.let { gone[it] = true }
                group.head != null -> summarised += group.head
                else -> summaries += RawError.summaryOf(group.loc, group.eval)
            }
        }
        val kept =
            errors.mapIndexedNotNull { index, error ->
                when {
                    gone[index] -> null
                    index in summarised -> error.asSummary()
                    else -> error
                }
            }
        return kept + summaries
    }

    // The group a branch error at [position] of its evaluation path belongs to: the head's, else one made for the
    // instance location that the steps of the path lead to.
    private fun groupOf(
        groups: MutableMap<Pair<List<String>, List<String>>, Group>,
        error: RawError,
        position: Int,
    ): Group? {
        val eval = error.eval.subList(0, position + 1)
        for (length in error.loc.size downTo 0) groups[eval to error.loc.subList(0, length)]?.let { return it }
        val length = instanceSteps(error.eval, position)
        if (length > error.loc.size) return null
        val loc = error.loc.subList(0, length)
        return Group(null, eval, loc).also { groups[eval to loc] = it }
    }

    // How many steps into the instance the first [upTo] steps of an evaluation path went: a `properties` name or
    // pattern, `items`, `prefixItems` or `contains` with its optional index and the other keywords that descend into
    // one child each are one step; combinators, `$ref`, `if`/`then`/`else`, `not` and dependencies stay where they are.
    internal fun instanceSteps(
        eval: List<String>,
        upTo: Int,
    ): Int {
        var steps = 0
        var at = 0
        while (at < upTo) {
            val keyword = eval[at]
            when {
                keyword in NAMED_CHILD -> {
                    steps++
                    at += 2
                }

                keyword in INDEXED_CHILD -> {
                    steps++
                    at += if (eval.getOrNull(at + 1)?.toIntOrNull() != null) 2 else 1
                }

                keyword in ONE_CHILD -> {
                    steps++
                    at++
                }

                keyword in SAME_INSTANCE -> {
                    at += 2
                }

                else -> {
                    at++
                }
            }
        }
        return steps
    }

    // The number of the branch when [eval] has `oneOf`/`anyOf` and a branch number at [position], else null.
    internal fun branchAt(
        eval: List<String>,
        position: Int,
    ): Int? {
        if (eval[position] !in BRANCHING || position + 1 >= eval.size) return null
        if (position > 0 && eval[position - 1] in NAME_MAPS) return null
        return eval[position + 1].toIntOrNull()
    }

    // The index of the one branch that got furthest, null when two are equally far.
    private fun clearlyBest(branches: List<List<RawError>>): Int? {
        val scores = branches.map { branch -> branch.maxOf(::depth) to -branch.size }
        val top = scores.maxWith(compareBy({ it.first }, { it.second }))
        return scores.indexOf(top).takeIf { scores.count { it == top } == 1 }
    }

    private fun depth(error: RawError) =
        error.loc.size + if (error.keyword in RawError.UNKNOWN_KEYS && error.property != null) 1 else 0

    private fun dropUnevaluated(errors: List<RawError>): List<RawError> {
        val above = HashSet<List<String>>()
        for (error in errors) {
            if (error.keyword in UNEVALUATED) continue
            for (length in 0 until error.loc.size) above += error.loc.subList(0, length)
        }
        return errors.filter { it.keyword !in UNEVALUATED || it.loc !in above }
    }

    private fun dedupe(errors: List<RawError>): List<RawError> {
        val seen = HashSet<Triple<List<String>, String, String?>>()
        return errors.filter { seen.add(Triple(it.loc, it.keyword, it.property)) }
    }
}
