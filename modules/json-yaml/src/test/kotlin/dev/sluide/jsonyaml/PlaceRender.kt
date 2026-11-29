package dev.sluide.jsonyaml

/**
 * [marked] has `‸` at the caret (removed before the call) and `\n` for a line break. The result: the text with `«»`
 * around the replaced token, then `doc ROLE path keys quoted indent`, or `null` for no place.
 */
internal fun unescape(text: String) = text.replace("\\n", "\n").replace("\\r", "\r").replace("\\t", "\t")

internal fun renderPlace(
    marked: String,
    yaml: Boolean,
    dialect: JsonDialect? = null,
): String {
    val raw = unescape(marked)
    val caret = raw.indexOf('‸')
    val text = raw.removeRange(caret, caret + 1)
    val found = CompletionPlaces.at(text, caret, yaml, dialect) ?: return "null"
    val shown =
        StringBuilder(text)
            .insert(found.replaceEnd, '»')
            .insert(found.replaceStart, '«')
    val path =
        if (found.path.isEmpty()) {
            "-"
        } else {
            found.path.joinToString("/") {
                when (it) {
                    is PathSegment.Key -> it.name
                    is PathSegment.Index -> "#${it.index}"
                }
            }
        }
    val keys = found.presentKeys.sorted().joinToString(",")
    return "$shown;${found.document} ${found.role} $path keys=$keys q=${found.quoted} " +
        "i=[${found.indent}]"
}
