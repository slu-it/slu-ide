package dev.sluide.jsonyaml

import org.yaml.snakeyaml.error.YAMLException
import org.yaml.snakeyaml.reader.StreamReader
import org.yaml.snakeyaml.scanner.ScannerImpl
import org.yaml.snakeyaml.tokens.AnchorToken
import org.yaml.snakeyaml.tokens.Token
import java.io.StringReader

/** An `&name` token above an alias: its name span and the document it is in (from 0, counted by the tokens). */
internal class TokenAnchor(
    val name: String,
    val nameStart: Int,
    val nameEnd: Int,
    val document: Int,
)

/**
 * What the scanner's tokens say about the `*` at an offset, without the parser: the text up to it is scanned, so an
 * error or an unfinished structure behind or around it does not matter.
 */
internal object YamlAliasTokens {
    /**
     * The anchor tokens of the document of the alias token that starts at [star], in text order, or null when the
     * scanner reads no alias token there (the `*` is in a comment, a quoted or plain scalar or a block scalar) or
     * fails before it.
     */
    fun anchorsAbove(
        text: String,
        star: Int,
    ): List<TokenAnchor>? {
        // the alias token wants a name after the star, the caret may have none yet. At a line start in a block
        // mapping the alias is a required simple key and the scanner fails without a `:` behind it: then ` :` is added.
        return scan(text.substring(0, star) + "*x", star) ?: scan(text.substring(0, star) + "*x :", star)
    }

    private fun scan(
        head: String,
        star: Int,
    ): List<TokenAnchor>? {
        val offsets = YamlOffsets(head)
        val scanner = ScannerImpl(StreamReader(StringReader(head)), YamlChecks.options())
        val found = ArrayList<TokenAnchor>()
        var documents = 0
        var open = false
        try {
            while (scanner.checkToken()) {
                val token = scanner.getToken()
                when (token.tokenId) {
                    Token.ID.StreamStart, Token.ID.Directive -> {}

                    Token.ID.DocumentStart -> {
                        documents++
                        open = true
                    }

                    Token.ID.DocumentEnd -> {
                        open = false
                    }

                    else -> {
                        if (!open) {
                            documents++
                            open = true
                        }
                        if (token is AnchorToken) {
                            val end = offsets.offset(token.endMark)
                            found.add(TokenAnchor(token.value, end - token.value.length, end, documents - 1))
                        } else if (token.tokenId == Token.ID.Alias && offsets.offset(token.startMark) == star) {
                            return found.filter { it.document == documents - 1 }
                        }
                    }
                }
            }
            return null
        } catch (_: YAMLException) {
            return null
        } catch (_: NumberFormatException) {
            return null
        }
    }
}
