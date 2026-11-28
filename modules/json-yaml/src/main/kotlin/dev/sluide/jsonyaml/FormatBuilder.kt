package dev.sluide.jsonyaml

/**
 * A [StringBuilder] that refuses to grow past [maxLength] characters: every append checks first, so a transform that
 * would write gigabytes (a 100 000-deep array indented line by line) stops at the limit instead of after it.
 * Throws [TooLarge]; the transform's caller turns it into [FormatRefusals.TOO_LARGE].
 */
internal class FormatBuilder(
    private val maxLength: Int = MAX_LENGTH,
) {
    /** The result would be longer than the limit. */
    class TooLarge : RuntimeException(null, null, false, false)

    private val out = StringBuilder()

    val length: Int get() = out.length

    fun append(c: Char) {
        reserve(1)
        out.append(c)
    }

    fun append(s: String) {
        reserve(s.length.toLong())
        out.append(s)
    }

    /** `text[start, end)`. */
    fun append(
        text: String,
        start: Int,
        end: Int,
    ) {
        reserve((end - start).toLong())
        out.append(text, start, end)
    }

    /** [unit] [times] times. */
    fun appendRepeated(
        unit: String,
        times: Int,
    ) {
        reserve(unit.length.toLong() * times)
        repeat(times) { out.append(unit) }
    }

    private fun reserve(extra: Long) {
        if (out.length + extra > maxLength) throw TooLarge()
    }

    override fun toString() = out.toString()

    companion object {
        /** 64 MiB of characters. */
        const val MAX_LENGTH = 64 * 1024 * 1024
    }
}
