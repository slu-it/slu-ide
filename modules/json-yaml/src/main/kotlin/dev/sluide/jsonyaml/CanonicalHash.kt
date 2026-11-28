package dev.sluide.jsonyaml

/** A 128-bit fingerprint of a data tree. */
internal data class DataHash(
    val high: Long,
    val low: Long,
)

/**
 * The canonical form behind the Sort Keys re-check, as a streaming fingerprint: the input's and the output's tree are
 * fed event by event (no recursion, nothing kept per node), and two texts hold the same data when the fingerprints
 * are equal. Sequences hash in order; the entries of a mapping hash as a set, so that the order of keys (the one
 * thing Sort Keys changes) does not matter, but every key, value, style, tag and anchor does. Comments never get here.
 * Not a defence against forged collisions: it guards against our own bugs.
 */
internal class CanonicalHash {
    private class Frame(
        val mapping: Boolean,
        val labelHigh: Long,
        val labelLow: Long,
    ) {
        var high = 0L
        var low = 0L
        var count = 0L
        var keyHigh = 0L
        var keyLow = 0L
        var haveKey = false
    }

    private val stack = ArrayList<Frame>()
    private val root = Frame(false, 0, 0)

    /** Opens a mapping or a sequence described by [label] (kind, style, tag, anchor). */
    fun open(
        mapping: Boolean,
        label: String,
    ) {
        val high = text(SEED_HIGH, PRIME_HIGH, label, 0, label.length)
        val low = text(SEED_LOW, PRIME_LOW, label, 0, label.length)
        stack.add(Frame(mapping, high, low))
    }

    /** Closes the innermost collection and hands it to its parent. */
    fun close() {
        val frame = stack.removeAt(stack.size - 1)
        deliver(
            mix(frame.labelHigh + frame.high * K1 + frame.count),
            mix(frame.labelLow + frame.low * K2 + frame.count),
        )
    }

    /** A leaf described by [label] with the text `value[from, to)`. */
    fun leaf(
        label: String,
        value: String,
        from: Int,
        to: Int,
    ) {
        val labelHigh = text(SEED_HIGH, PRIME_HIGH, label, 0, label.length)
        val labelLow = text(SEED_LOW, PRIME_LOW, label, 0, label.length)
        deliver(
            mix(labelHigh * K1 + text(SEED_HIGH, PRIME_HIGH, value, from, to)),
            mix(labelLow * K2 + text(SEED_LOW, PRIME_LOW, value, from, to)),
        )
    }

    /** The fingerprint of everything delivered at the top level (after every collection was closed). */
    fun result() = DataHash(mix(root.high + root.count), mix(root.low + root.count))

    private fun deliver(
        high: Long,
        low: Long,
    ) {
        val frame = stack.lastOrNull() ?: root
        if (!frame.mapping) {
            frame.high = mix(frame.high * K1 + high)
            frame.low = mix(frame.low * K2 + low)
            frame.count++
        } else if (!frame.haveKey) {
            frame.keyHigh = high
            frame.keyLow = low
            frame.haveKey = true
        } else {
            frame.high += mix(frame.keyHigh * K1 + high + 1)
            frame.low += mix(frame.keyLow * K2 + low + 2)
            frame.count++
            frame.haveKey = false
        }
    }

    private fun text(
        seed: Long,
        prime: Long,
        s: String,
        from: Int,
        to: Int,
    ): Long {
        var h = seed
        for (i in from until to) h = (h xor s[i].code.toLong()) * prime
        return mix(h xor (to - from).toLong())
    }

    private fun mix(value: Long): Long {
        var z = value + GOLDEN
        z = (z xor (z ushr 30)) * MIX1
        z = (z xor (z ushr 27)) * MIX2
        return z xor (z ushr 31)
    }

    private companion object {
        const val GOLDEN = -0x61c8864680b583ebL
        const val MIX1 = -0x40a7b892e31b1a47L
        const val MIX2 = -0x6b2fb644ecceee15L
        const val K1 = 0x9E3779B1L
        const val K2 = 0x85EBCA77L
        const val SEED_HIGH = -0x340d631b7bdddcdbL
        const val SEED_LOW = 0x27d4eb2f165667c5L
        const val PRIME_HIGH = 0x100000001b3L
        const val PRIME_LOW = 0x1000193L
    }
}

/** The data of a JSON text for the Sort Keys re-check. */
internal object JsonSortCanonical {
    private class Handler(
        private val text: String,
        private val hash: CanonicalHash,
    ) : JsonHandler {
        override fun beginObject(start: Int) = hash.open(true, "{")

        override fun endObject(end: Int) = hash.close()

        override fun beginArray(start: Int) = hash.open(false, "[")

        override fun endArray(end: Int) = hash.close()

        override fun key(
            start: Int,
            end: Int,
        ) = hash.leaf("k", text, start, end)

        override fun value(
            start: Int,
            end: Int,
        ) = hash.leaf("v", text, start, end)
    }

    /** The fingerprint of [text] (one value, or one per non-blank line in JSON Lines), null when it is invalid. */
    fun of(
        text: String,
        dialect: JsonDialect,
    ): DataHash? {
        val hash = CanonicalHash()
        val parser = JsonParser(text, Handler(text, hash)) { false }
        if (dialect != JsonDialect.LINES) {
            return if (parser.parse(JsonLines.bomLength(text), text.length) == null) hash.result() else null
        }
        var valid = true
        JsonLines.forEach(text) { from, to, _ ->
            if (!(from until to).all { text[it].isWhitespace() }) valid = parser.parse(from, to) == null
            valid
        }
        return if (valid) hash.result() else null
    }
}
