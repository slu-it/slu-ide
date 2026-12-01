package dev.sluide.editors.intelligence.keypath

/** More crumbs than these show shortened. */
private const val MAX_SHOWN = 8

/** How many of the last crumbs a shortened path shows. */
private const val LAST_SHOWN = 6

/**
 * The crumbs the status item shows of [crumbs]: all of them up to eight, else the first, `null` for `…`, and the last
 * six (ADR 0197).
 */
internal fun <T> shownCrumbs(crumbs: List<T>): List<T?> =
    if (crumbs.size <= MAX_SHOWN) crumbs else listOf(crumbs.first(), null) + crumbs.takeLast(LAST_SHOWN)
