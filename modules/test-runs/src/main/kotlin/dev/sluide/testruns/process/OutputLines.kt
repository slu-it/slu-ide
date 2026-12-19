package dev.sluide.testruns.process

/**
 * The longest line kept as one; a longer one is cut into lines of this length, so that output without line breaks (a
 * binary dump) cannot grow one line without bound.
 */
internal const val MAX_LINE_CHARS = 64 * 1024

/**
 * Cuts decoded output into lines without their line breaks and hands each line to [emit]. A `\r` is dropped; one that
 * no line break follows starts the line over, as in a terminal, so that only the last frame of a progress bar is kept.
 * A backspace moves back one character and what follows overwrites, as in a terminal (the echoed `^D\b\b` of the end
 * of file typed into the terminal on macOS).
 */
internal class LineSplitter(
    private val maxLine: Int = MAX_LINE_CHARS,
    private val emit: (String) -> Unit,
) {
    private val line = StringBuilder()

    /** Whether a `\r` came after the last character of [line]; a line break after it makes no difference. */
    private var returned = false

    /** Where the next character goes in [line]: before its end after a backspace. */
    private var cursor = 0

    /** The first [count] characters of [chars], the next part of the output. */
    fun feed(
        chars: CharArray,
        count: Int,
    ) {
        for (index in 0 until count) {
            when (val char = chars[index]) {
                '\n' -> {
                    emitLine()
                }

                '\r' -> {
                    returned = true
                }

                '\b' -> {
                    if (cursor > 0) cursor--
                }

                else -> {
                    if (returned) {
                        line.setLength(0)
                        cursor = 0
                        returned = false
                    }
                    if (cursor < line.length) {
                        line.setCharAt(cursor, char)
                    } else {
                        if (line.length == maxLine) emitLine()
                        line.append(char)
                    }
                    cursor++
                }
            }
        }
    }

    /** The output ended: the last line, if it has no line break. */
    fun end() {
        if (line.isNotEmpty()) emitLine()
    }

    private fun emitLine() {
        emit(line.toString())
        line.setLength(0)
        cursor = 0
    }
}

/**
 * The escape sequences programs write into a terminal (ECMA-48): control sequences (colours, cursor moves, erasing),
 * operating system commands ended by BEL or ST (window titles, links) and character set designations (terminfo's reset
 * `ESC ( B`).
 */
private val ESCAPES =
    Regex("""\u001B\[[0-?]*[ -/]*[@-~]|\u001B][^\u0007\u001B]*(?:\u0007|\u001B\\)|\u001B[ -/]+[0-~]""")

/**
 * [line] without the terminal's escape sequences: the output comes from a pseudo terminal, and test programs colour
 * their results there by themselves (libtest does, whatever `CARGO_TERM_COLOR` says, ADR 0217).
 */
internal fun withoutEscapes(line: String): String = line.replace(ESCAPES, "")
