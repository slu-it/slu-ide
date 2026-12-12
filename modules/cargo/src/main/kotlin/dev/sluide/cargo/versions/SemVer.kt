package dev.sluide.cargo.versions

/** A semver version `MAJOR.MINOR.PATCH[-pre]` (build metadata is dropped); ordered by semver's precedence. */
internal data class SemVer(
    val major: Long,
    val minor: Long,
    val patch: Long,
    val pre: List<String> = emptyList(),
) : Comparable<SemVer> {
    val isPreRelease: Boolean get() = pre.isNotEmpty()

    fun hasSameCore(other: SemVer): Boolean = major == other.major && minor == other.minor && patch == other.patch

    override fun compareTo(other: SemVer): Int {
        val core = compareValuesBy(this, other, SemVer::major, SemVer::minor, SemVer::patch)
        return when {
            core != 0 -> core
            pre.isEmpty() && other.pre.isEmpty() -> 0
            pre.isEmpty() -> 1
            other.pre.isEmpty() -> -1
            else -> comparePre(pre, other.pre)
        }
    }

    private fun comparePre(
        a: List<String>,
        b: List<String>,
    ): Int {
        for (i in 0 until minOf(a.size, b.size)) {
            val x = a[i]
            val y = b[i]
            val xNum = x.all { it in '0'..'9' }
            val yNum = y.all { it in '0'..'9' }
            val c =
                when {
                    xNum && yNum -> x.toBigInteger().compareTo(y.toBigInteger())
                    xNum -> -1
                    yNum -> 1
                    else -> x.compareTo(y)
                }
            if (c != 0) return c
        }
        return a.size.compareTo(b.size)
    }

    override fun toString(): String = "$major.$minor.$patch" + if (pre.isEmpty()) "" else "-" + pre.joinToString(".")

    companion object {
        private const val MAX_DIGITS = 18

        /** A whole version, or null when it is not `MAJOR.MINOR.PATCH` with an optional pre-release. */
        fun parse(text: String): SemVer? {
            val parts = splitParts(text.trim()) ?: return null
            if (parts.numbers.size != 3) return null
            return SemVer(parts.numbers[0], parts.numbers[1], parts.numbers[2], parts.pre)
        }

        /** The numbers of `1`, `1.2` or `1.2.3` with the pre-release (only after three numbers), or null. */
        fun splitParts(text: String): Parts? {
            val noBuild = text.substringBefore('+')
            val build = if ('+' in text) text.substringAfter('+') else null
            if (build != null && !build.split('.').all(::validIdentifier)) return null
            val core = noBuild.substringBefore('-')
            val preText = if (noBuild.contains('-')) noBuild.substringAfter('-') else null
            val numbers = core.split('.').map { number(it) ?: return null }
            if (numbers.size > 3) return null
            val pre =
                if (preText == null) {
                    emptyList()
                } else {
                    if (numbers.size != 3) return null
                    preText.split('.').also { ids ->
                        if (ids.any {
                                !validIdentifier(it) || (
                                    it.all { c ->
                                        c in '0'..'9'
                                    } && hasLeadingZero(it)
                                )
                            }
                        ) {
                            return null
                        }
                    }
                }
            return Parts(numbers, pre)
        }

        private fun number(text: String): Long? =
            if (text.isEmpty() || text.length > MAX_DIGITS || text.any { it !in '0'..'9' } || hasLeadingZero(text)) {
                null
            } else {
                text.toLong()
            }

        private fun hasLeadingZero(text: String): Boolean = text.length > 1 && text[0] == '0'

        private fun validIdentifier(text: String): Boolean =
            text.isNotEmpty() && text.all { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' || it == '-' }
    }

    /** The numbers and pre-release identifiers of a possibly partial version. */
    class Parts(
        val numbers: List<Long>,
        val pre: List<String>,
    )
}
