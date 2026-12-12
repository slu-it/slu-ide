package dev.sluide.cargo.versions

/** Cargo's version requirements (`^1.2`, `~1.2.3`, `>=1, <2`, `1.*`) matched against semver versions. */
object CargoRequirements {
    /** Whether [version] satisfies [requirement]; false when either does not parse. */
    fun matches(
        requirement: String,
        version: String,
    ): Boolean {
        val parsed = parse(requirement) ?: return false
        val semver = SemVer.parse(version) ?: return false
        return parsed.matches(semver)
    }

    /** Whether [requirement] parses. */
    fun isValid(requirement: String): Boolean = parse(requirement) != null

    /** Whether some comparator of [requirement] names a pre-release version. */
    fun namesPreRelease(requirement: String): Boolean = parse(requirement)?.namesPreRelease == true

    internal fun parse(requirement: String): Requirement? {
        val comparators = requirement.split(',').map { parseComparator(it.trim()) ?: return null }
        // Like Cargo, `*` stands alone; it has no bounds, which no other comparator has
        if (comparators.size > 1 && comparators.any { it.lower == null && it.upper == null }) return null
        return Requirement(comparators)
    }

    /** One bound of a range. */
    internal class Bound(
        val version: SemVer,
        val inclusive: Boolean,
    )

    /** One comparator as a range; [preBase] is the `major.minor.patch` it names when it names a pre-release. */
    internal class Comparator(
        val lower: Bound?,
        val upper: Bound?,
        val preBase: SemVer?,
    ) {
        fun matches(version: SemVer): Boolean = lowerOk(version) && upperOk(version)

        private fun lowerOk(version: SemVer): Boolean =
            lower == null || version.compareTo(lower.version).let { if (lower.inclusive) it >= 0 else it > 0 }

        private fun upperOk(version: SemVer): Boolean =
            upper == null || version.compareTo(upper.version).let { if (upper.inclusive) it <= 0 else it < 0 }
    }

    /** A requirement: all [comparators] must match (comma means AND). */
    internal class Requirement(
        private val comparators: List<Comparator>,
    ) {
        val namesPreRelease: Boolean get() = comparators.any { it.preBase != null }

        fun matches(version: SemVer): Boolean {
            if (!comparators.all { it.matches(version) }) return false
            if (!version.isPreRelease) return true
            return comparators.any { it.preBase?.hasSameCore(version) == true }
        }
    }

    private val operators = listOf(">=", "<=", ">", "<", "=", "^", "~")
    private val wildcards = setOf("*", "x", "X")

    /** A version with fewer than three numbers and/or a wildcard: `1`, `1.2`, `1.*`, `*`. */
    internal class Partial(
        val numbers: List<Long>,
        val pre: List<String>,
        val wildcard: Boolean,
    )

    internal fun parsePartial(text: String): Partial? {
        if (text in wildcards) return Partial(emptyList(), emptyList(), true)
        // Like Cargo: a wildcard in the minor place may be followed by one in the patch place, never by a number
        var core = text
        var stripped = 0
        while (stripped < 2 && wildcards.any { core.endsWith(".$it") }) {
            core = core.dropLast(2)
            stripped++
        }
        val parts = SemVer.splitParts(core) ?: return null
        if (stripped > 0 && (parts.numbers.size > 2 || (stripped == 2 && parts.numbers.size > 1))) return null
        return Partial(parts.numbers, parts.pre, stripped > 0)
    }

    private fun lowest(partial: Partial) =
        SemVer(
            partial.numbers[0],
            partial.numbers.getOrElse(1) { 0 },
            partial.numbers.getOrElse(2) { 0 },
            partial.pre,
        )

    /** The version with the [count]th number raised by one and the following ones zero. */
    private fun bump(
        numbers: List<Long>,
        count: Int,
    ): SemVer =
        when (count) {
            1 -> SemVer(numbers[0] + 1, 0, 0)
            2 -> SemVer(numbers[0], numbers[1] + 1, 0)
            else -> SemVer(numbers[0], numbers[1], numbers[2] + 1)
        }

    private fun caretUpper(numbers: List<Long>): SemVer =
        when {
            numbers[0] > 0 || numbers.size == 1 -> bump(numbers, 1)
            numbers.size == 2 || numbers[1] > 0 -> bump(numbers, 2)
            else -> bump(numbers, 3)
        }

    private fun parseComparator(text: String): Comparator? {
        val op = operators.firstOrNull { text.startsWith(it) }.orEmpty()
        val partial = parsePartial(text.removePrefix(op).trim()) ?: return null
        val numbers = partial.numbers
        if (numbers.isEmpty()) return if (op.isEmpty()) Comparator(null, null, null) else null
        val low = lowest(partial)
        val preBase = if (partial.pre.isEmpty()) null else SemVer(numbers[0], numbers[1], numbers[2])
        val size = numbers.size
        val closed = Bound(low, true)
        return when {
            (op.isEmpty() && partial.wildcard) || (op == "=" && size < 3) -> {
                Comparator(closed, Bound(bump(numbers, size), false), preBase)
            }

            op == "=" -> {
                Comparator(closed, closed, preBase)
            }

            op == "~" -> {
                Comparator(closed, Bound(bump(numbers, minOf(size, 2)), false), preBase)
            }

            op == "" || op == "^" -> {
                Comparator(closed, Bound(caretUpper(numbers), false), preBase)
            }

            op == ">=" -> {
                Comparator(closed, null, preBase)
            }

            op == "<" -> {
                Comparator(null, Bound(low, false), preBase)
            }

            op == ">" -> {
                if (size == 3) {
                    Comparator(Bound(low, false), null, preBase)
                } else {
                    Comparator(Bound(bump(numbers, size), true), null, preBase)
                }
            }

            size == 3 -> {
                Comparator(null, Bound(low, true), preBase)
            }

            else -> {
                Comparator(null, Bound(bump(numbers, size), false), preBase)
            }
        }
    }
}
