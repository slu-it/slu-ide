package dev.sluide.cargo.versions

/**
 * A hint that a dependency's requirement misses the newest version: the [newest] candidate, the [newestMatching] one
 * (null when none matches), the [message] for the editor and the fix ([fixTitle], [replacement] for the requirement
 * text; both null when the requirement cannot keep its form).
 */
data class VersionHint(
    val newest: String,
    val newestMatching: String?,
    val message: String,
    val fixTitle: String?,
    val replacement: String?,
)

/** Decides which dependencies get a "newer version" hint and how the fix rewrites the requirement. */
object VersionHints {
    /**
     * The hint for [dependency] given the crate's [versions]; null when the newest version matches the requirement,
     * the requirement does not parse, or there is no candidate version. Yanked versions are never candidates, and
     * pre-releases are only when the requirement names one.
     */
    fun hint(
        dependency: CrateDependency,
        versions: List<IndexVersion>,
    ): VersionHint? {
        val requirement = CargoRequirements.parse(dependency.requirement) ?: return null
        val candidates =
            versions
                .asSequence()
                .filter { !it.yanked }
                .mapNotNull { version -> SemVer.parse(version.version)?.let { it to version.version } }
                .filter { !it.first.isPreRelease || requirement.namesPreRelease }
                .toList()
        val newest = candidates.maxByOrNull { it.first } ?: return null
        if (requirement.matches(newest.first)) return null
        val matching = candidates.filter { requirement.matches(it.first) }.maxByOrNull { it.first }?.second
        val shown = dependency.requirement
        val message =
            if (matching == null) {
                "Newer version ${newest.second} available (no version matches \"$shown\")"
            } else {
                "Newer version ${newest.second} available ($matching is the newest that matches \"$shown\")"
            }
        val replacement = updatedRequirement(shown, newest.second)
        return VersionHint(
            newest.second,
            matching,
            message,
            replacement?.let { "Update to ${newest.second}" },
            replacement,
        )
    }

    /** The requirement rewritten for [version] with its operator and number of parts, or null when it cannot keep its form. */
    fun updatedRequirement(
        requirement: String,
        version: String,
    ): String? {
        val text = requirement.trim()
        val operator = text.take(1).takeIf { it in setOf("^", "~", "=") }.orEmpty()
        val body = text.removePrefix(operator).trim()
        val partial = CargoRequirements.parsePartial(body) ?: return null
        if (partial.numbers.isEmpty()) return null
        val target = SemVer.parse(version) ?: return null
        val wildcard = if (partial.wildcard) "." + body.last() else ""
        if (target.isPreRelease) return if (partial.wildcard) null else operator + target
        val numbers = listOf(target.major, target.minor, target.patch).take(partial.numbers.size)
        return operator + numbers.joinToString(".") + wildcard
    }
}
