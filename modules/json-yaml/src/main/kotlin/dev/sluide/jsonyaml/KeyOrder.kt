package dev.sluide.jsonyaml

/**
 * The order Sort Keys puts keys in: runs of ASCII digits compare by their number (`a2` before `a10`), other characters
 * by their code point folded to one case, and what still ties (`a01` and `a1`, `Name` and `name`) by plain code point
 * order, not by UTF-16 units (which would put a surrogate pair before U+E000). The order is total, so a stable sort
 * gives a stable result.
 */
object KeyOrder : Comparator<String> {
    override fun compare(
        a: String,
        b: String,
    ): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a.codePointAt(i)
            val cb = b.codePointAt(j)
            if (isDigit(ca) && isDigit(cb)) {
                val ie = digitsEnd(a, i)
                val je = digitsEnd(b, j)
                val c = compareNumbers(a, i, ie, b, j, je)
                if (c != 0) return c
                i = ie
                j = je
            } else {
                val fa = fold(ca)
                val fb = fold(cb)
                if (fa != fb) return fa.compareTo(fb)
                i += Character.charCount(ca)
                j += Character.charCount(cb)
            }
        }
        if (i < a.length) return 1
        if (j < b.length) return -1
        return compareCodePoints(a, b)
    }

    private fun isDigit(codePoint: Int) = codePoint in '0'.code..'9'.code

    private fun fold(codePoint: Int) = Character.toLowerCase(Character.toUpperCase(codePoint))

    private fun digitsEnd(
        s: String,
        from: Int,
    ): Int {
        var p = from
        while (p < s.length && s[p] in '0'..'9') p++
        return p
    }

    /** The numbers `a[from, end)` and `b[from, end)` (digits only) by value, without leading zeros. */
    private fun compareNumbers(
        a: String,
        aFrom: Int,
        aEnd: Int,
        b: String,
        bFrom: Int,
        bEnd: Int,
    ): Int {
        var i = aFrom
        var j = bFrom
        while (i < aEnd && a[i] == '0') i++
        while (j < bEnd && b[j] == '0') j++
        val byLength = (aEnd - i).compareTo(bEnd - j)
        if (byLength != 0) return byLength
        while (i < aEnd) {
            val c = a[i++].compareTo(b[j++])
            if (c != 0) return c
        }
        return 0
    }

    private fun compareCodePoints(
        a: String,
        b: String,
    ): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a.codePointAt(i)
            val cb = b.codePointAt(j)
            if (ca != cb) return ca.compareTo(cb)
            i += Character.charCount(ca)
            j += Character.charCount(cb)
        }
        return (a.length - i).compareTo(b.length - j)
    }
}
