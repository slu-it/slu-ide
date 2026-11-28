package dev.sluide.jsonyaml

/**
 * The canonical form behind the Sort Keys re-check, as a streaming 64-bit fingerprint: the input's and the output's
 * tree are fed event by event (no recursion, nothing kept per node), and two texts hold the same data when the
 * fingerprints are equal. Sequences hash in order; the entries of a mapping hash as a set, so that the order of keys
 * (the one thing Sort Keys changes) does not matter, but every key, value, style, tag and anchor does. Comments never
 * get here. It guards against our own bugs, not against forged collisions.
 */
internal class CanonicalHash {
    private class Frame(
        val mapping: Boolean,
        val label: Long,
    ) {
        var sum = 0L
        var key = 0L
        var haveKey = false
    }

    private val stack = ArrayList<Frame>()
    private val root = Frame(false, 0)

    /** Opens a mapping or a sequence described by [label] (kind, style, tag, anchor). */
    fun open(
        mapping: Boolean,
        label: String,
    ) {
        stack.add(Frame(mapping, text(label, 0, label.length)))
    }

    /** Closes the innermost collection and hands it to its parent. */
    fun close() {
        val frame = stack.removeAt(stack.size - 1)
        deliver(combine(frame.label, frame.sum))
    }

    /** A leaf described by [label] with the text `value[from, to)`. */
    fun leaf(
        label: String,
        value: String,
        from: Int,
        to: Int,
    ) {
        deliver(combine(text(label, 0, label.length), text(value, from, to)))
    }

    /** The fingerprint of everything delivered at the top level (after every collection was closed). */
    fun result() = root.sum

    private fun deliver(hash: Long) {
        val frame = stack.lastOrNull() ?: root
        when {
            !frame.mapping -> {
                frame.sum = combine(frame.sum, hash)
            }

            !frame.haveKey -> {
                frame.key = hash
                frame.haveKey = true
            }

            else -> {
                frame.sum += combine(frame.key, hash)
                frame.haveKey = false
            }
        }
    }

    private fun text(
        s: String,
        from: Int,
        to: Int,
    ): Long {
        var h = SEED
        for (i in from until to) h = combine(h, s[i].code.toLong())
        return h
    }

    private fun combine(
        a: Long,
        b: Long,
    ): Long {
        var z = a * FACTOR + b + GOLDEN
        z = (z xor (z ushr 30)) * MIX1
        z = (z xor (z ushr 27)) * MIX2
        return z xor (z ushr 31)
    }

    private companion object {
        const val SEED = 0x27d4eb2f165667c5L
        const val FACTOR = 0x9E3779B1L
        const val GOLDEN = -0x61c8864680b583ebL
        const val MIX1 = -0x40a7b892e31b1a47L
        const val MIX2 = -0x6b2fb644ecceee15L
    }
}
