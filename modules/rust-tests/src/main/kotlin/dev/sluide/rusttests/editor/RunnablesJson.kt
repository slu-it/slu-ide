package dev.sluide.rusttests.editor

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import dev.sluide.rusttests.RunnableKind
import dev.sluide.rusttests.RustRunnable
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** The label prefixes of rust-analyzer's runnables and their kinds; `test-mod ` before `test `. */
private val PREFIXES =
    listOf(
        "test-mod " to RunnableKind.MODULE,
        "test " to RunnableKind.TEST,
        "doctest " to RunnableKind.DOC_TEST,
        "bench " to RunnableKind.BENCH,
        "run " to RunnableKind.BINARY,
    )

/**
 * rust-analyzer's answer to `experimental/runnables` for a document as [RustRunnable]s (ADR 0217); `null` for the
 * answer it gives before it has loaded the workspace: entries, none of which names a workspace root (measured: one
 * `cargo check --workspace` without a location, `runnables-early.jsonl` L24; every answer after the load names the
 * root in each entry). Entries without a location (`cargo check -p demo --all-targets`) are skipped. The name is the
 * label without its prefix; the ▶ line is the start of `targetSelectionRange` (the name; a doc test's first doc-comment
 * line), the lines those of `targetRange`. A module whose name starts the file (`targetSelectionRange` at 0:0: the
 * crate root, a file module) covers the whole file.
 */
internal fun runnablesOf(answer: JsonElement?): List<RustRunnable>? {
    val entries = (answer as? JsonArray)?.mapNotNull { it as? JsonObject } ?: return emptyList()
    if (entries.isNotEmpty() && entries.none { it.objectAt("args")?.stringAt("workspaceRoot") != null }) return null
    return entries.mapNotNull(::runnableOf)
}

/**
 * A listener for the params of rust-analyzer's `experimental/serverStatus` that calls [onQuiescent] for each one that
 * says quiescent, unless the one it heard before also did (runnables-reload.jsonl L226, L387); params without a boolean
 * `quiescent` change nothing. The first one it hears counts as following one that was not: a listener made while the
 * server loads hears the end of that load (runnables-opened.jsonl L37..L254), at the price of one more call for the
 * start's first status (L4) when it was made before. It lives as long as its subscription to the session, across
 * restarts: a new server's load begins with a status that is not quiescent (runnables-reload L17), so its end is
 * heard too.
 */
internal fun quiescentTransitions(onQuiescent: () -> Unit): (JsonElement?) -> Unit {
    var reloading = true
    return { params ->
        val quiescent = (params as? JsonObject)?.get("quiescent") as? JsonPrimitive
        if (quiescent != null && quiescent.isBoolean) {
            if (quiescent.asBoolean && reloading) onQuiescent()
            reloading = !quiescent.asBoolean
        }
    }
}

/** One entry with a location as a runnable; `null` for one without, of an unknown kind or of another shape. */
private fun runnableOf(entry: JsonObject): RustRunnable? {
    val location = entry.objectAt("location") ?: return null
    val label = entry.stringAt("label") ?: return null
    val (prefix, kind) = PREFIXES.firstOrNull { label.startsWith(it.first) } ?: return null
    val range = location.objectAt("targetRange") ?: return null
    val first = range.objectAt("start")?.lineAt() ?: return null
    val last = range.objectAt("end")?.lineAt() ?: return null
    val selection = location.objectAt("targetSelectionRange")?.objectAt("start") ?: return null
    val nameLine = selection.lineAt() ?: return null
    val args = entry.objectAt("args") ?: return null
    val root = args.stringAt("workspaceRoot")?.let(::pathOf) ?: return null
    return RustRunnable(
        kind,
        label.removePrefix(prefix),
        nameLine,
        first..last,
        kind == RunnableKind.MODULE && nameLine == 0 && selection.intAt("character") == 0,
        args.stringsAt("cargoArgs") ?: return null,
        args.stringsAt("executableArgs") ?: return null,
        root,
    )
}

private fun JsonObject.objectAt(key: String): JsonObject? = get(key) as? JsonObject

private fun JsonObject.stringAt(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.asString

private fun JsonObject.intAt(key: String): Int? = (get(key) as? JsonPrimitive)?.takeIf { it.isNumber }?.asInt

/** The `line` of a position, `null` unless it is a number from 0. */
private fun JsonObject.lineAt(): Int? = intAt("line")?.takeIf { it >= 0 }

/** A list of strings, `null` if it is none or holds anything else. */
private fun JsonObject.stringsAt(key: String): List<String>? {
    val array = get(key) as? JsonArray ?: return null
    val strings = array.mapNotNull { element -> (element as? JsonPrimitive)?.takeIf { it.isString }?.asString }
    return strings.takeIf { it.size == array.size() }
}

private fun pathOf(text: String): Path? =
    try {
        Path.of(text)
    } catch (_: InvalidPathException) {
        null
    }
