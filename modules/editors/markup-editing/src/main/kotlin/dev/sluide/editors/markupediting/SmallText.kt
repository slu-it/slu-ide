package dev.sluide.editors.markupediting

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.Path

/**
 * The text of another file a link names, whose headings or ids are wanted for completion and checks: only a regular
 * file (opening a named pipe or a device that a link names would block for ever), at most [maxBytes], strictly UTF-8
 * (a file in another encoding would give wrong ids). Null for anything else, and when it cannot be read (ADR 0211).
 * Reads the file; call it off the FX thread.
 */
fun readSmallText(
    path: Path,
    maxBytes: Int,
): String? =
    try {
        if (!Files.isRegularFile(path)) {
            null
        } else {
            val bytes = Files.newInputStream(path).use { it.readNBytes(maxBytes + 1) }
            if (bytes.size > maxBytes) {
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
