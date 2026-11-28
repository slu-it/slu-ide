package dev.sluide.jsonyaml

/** Rewrites a flow collection that stands on one line with normalized spacing. */
internal object YamlFlowSpacing {
    /**
     * The text of the flow collection of events `[first, after)`, from its opening bracket to its closing one: no
     * space inside the brackets or before `,` and `:`, one space after them. Scalars, aliases, anchors and tags are
     * copied as written.
     */
    fun rewrite(
        scan: YamlScan,
        first: Int,
        after: Int,
    ): String {
        val text = scan.text
        val out = StringBuilder()
        var needSpace = false
        var lastWord = false

        fun word(
            from: Int,
            to: Int,
        ) {
            if (needSpace) out.append(' ')
            out.append(text, from, to)
            needSpace = false
            lastWord = true
        }

        fun gap(
            from: Int,
            to: Int,
        ) {
            var p = from
            while (p < to) {
                val c = text[p]
                when {
                    c.isWhitespace() -> {
                        if (lastWord) needSpace = true
                        p++
                    }

                    c == '[' || c == '{' || c == '?' -> {
                        if (needSpace) out.append(' ')
                        out.append(c)
                        needSpace = c == '?'
                        lastWord = false
                        p++
                    }

                    c == ']' || c == '}' -> {
                        out.append(c)
                        needSpace = false
                        lastWord = true
                        p++
                    }

                    c == ',' || c == ':' -> {
                        out.append(c)
                        needSpace = true
                        lastWord = false
                        p++
                    }

                    else -> {
                        var q = p
                        while (q < to && !text[q].isWhitespace() && text[q] !in ",[]{}") q++
                        if (q == p) q++
                        word(p, q)
                        p = q
                    }
                }
                if (needSpace && p < to && (text[p] == ',' || text[p] == ':' || text[p] == ']' || text[p] == '}')) {
                    needSpace = false
                }
            }
        }

        var position = scan.content[first]
        for (k in first until after) {
            val kind = scan.kind[k]
            if ((kind != YamlEv.SCALAR && kind != YamlEv.ALIAS) || scan.start[k] >= scan.end[k]) continue
            gap(position, scan.start[k])
            var p = scan.start[k]
            // anchor and tag, then the node: one space between them
            while (p < scan.end[k] && (text[p] == '&' || text[p] == '!')) {
                var q = p
                while (q < scan.end[k] && !text[q].isWhitespace()) q++
                word(p, q)
                while (q < scan.end[k] && text[q].isWhitespace()) q++
                needSpace = q < scan.end[k]
                p = q
            }
            if (p < scan.end[k]) word(p, scan.end[k])
            position = scan.end[k]
        }
        gap(position, scan.end[after - 1])
        return out.toString()
    }
}
