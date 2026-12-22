package dev.sluide.pythontests.run

import tools.jackson.databind.JsonNode
import java.nio.file.InvalidPathException
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlin.time.toDuration

// runner.py's fields by their type: one that is missing or of another type is not there.

internal fun JsonNode.text(name: String): String? = get(name)?.takeIf { it.isString }?.stringValue()

internal fun JsonNode.items(name: String): List<JsonNode> = get(name)?.takeIf { it.isArray }?.toList().orEmpty()

internal fun JsonNode.int(name: String): Int? = get(name)?.takeIf { it.canConvertToInt() }?.intValue()

/** A time in seconds; `null` also for one below zero or longer than any test takes. */
internal fun JsonNode.seconds(name: String): Duration? =
    get(name)
        ?.takeIf { it.isNumber }
        ?.doubleValue()
        ?.takeIf { it >= 0 && it < LONGEST_SECONDS }
        ?.toDuration(DurationUnit.SECONDS)

/** Thirty years: a number from here on is not a duration. */
private const val LONGEST_SECONDS = 1e9

/** An absolute path. */
internal fun JsonNode.absolutePath(name: String): Path? {
    val text = text(name) ?: return null
    return try {
        Path.of(text).takeIf { it.isAbsolute }
    } catch (_: InvalidPathException) {
        null
    }
}

/** The classes and the function of a test: texts, at least one and not more than a tree can hold. */
internal fun JsonNode.names(): List<String>? {
    val items = items("names")
    if (items.size !in 1..MAX_NAMES || !items.all { it.isString }) return null
    return items.map { it.stringValue() }
}

/** More nesting than any test has; each name is a level of the results tree. */
private const val MAX_NAMES = 100
