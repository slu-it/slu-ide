package dev.sluide.editors.markdown.editing

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.Path

/** Longest Markdown file whose headings are read for `other.md#` completion and the anchor check: 1 MiB. */
internal const val MAX_ANCHOR_FILE_BYTES = 1024 * 1024

/**
 * The text of another Markdown file whose headings are wanted, for the completion and the anchor check alike: only a
 * regular file (opening a named pipe or a device that a link names would block for ever), at most
 * [MAX_ANCHOR_FILE_BYTES], strictly UTF-8 (a file in another encoding would give wrong ids). Null for anything else,
 * and when it cannot be read.
 */
internal fun readMarkdownText(path: Path): String? =
    try {
        if (!Files.isRegularFile(path)) {
            null
        } else {
            val bytes = Files.newInputStream(path).use { it.readNBytes(MAX_ANCHOR_FILE_BYTES + 1) }
            if (bytes.size > MAX_ANCHOR_FILE_BYTES) {
                null
            } else {
                Charsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString()
            }
        }
    } catch (_: IOException) {
        // CharacterCodingException is one: bytes that are no UTF-8.
        null
    }
