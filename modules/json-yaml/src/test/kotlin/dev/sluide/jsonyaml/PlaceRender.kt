package dev.sluide.jsonyaml

/**
 * [marked] has `‸` at the caret (removed before the call) and `\n` for a line break. The result: the text with `«»`
 * around the replaced token, then `doc ROLE path keys quoted indent`, or `null` for no place.
 */
internal fun renderPlace(
    marked: String,
    yaml: Boolean,
    dialect: JsonDialect? = null,
): String {
    val raw = marked.replace("\\n", "\n")
    val caret = raw.indexOf('‸')
    val text = raw.removeRange(caret, caret + 1)
    val found = CompletionPlaces.at(text, caret, yaml, dialect) ?: return "null"
    val shown =
        StringBuilder(text)
            .insert(found.replaceEnd, '»')
            .insert(found.replaceStart, '«')
    val path =
        found.path.joinToString("/") {
            when (it) {
                is PathSegment.Key -> it.name
                is PathSegment.Index -> "#${it.index}"
            }
        }
    val keys = found.presentKeys.sorted().joinToString(",")
    return "$shown;${found.document} ${found.role} ${path.ifEmpty { "-" }} keys=$keys q=${found.quoted} " +
        "i=[${found.indent}]"
}
