package dev.sluide.dockersandbox.ask

/** What an "Explain" request is about; [ExplainPrompt.of] turns it into the prompt. */
internal sealed interface ExplainSource {
    /** A saved file inside the project folder: reference only, unless dirty. */
    data class ProjectFile(
        val relativePath: String,
        val range: LineRange?,
        val text: String?,
        val dirty: Boolean,
    ) : ExplainSource

    /** A file the sandbox cannot see (scratch, library source, outside the project or project unknown). */
    data class OutsideFile(
        val fileName: String,
        val range: LineRange?,
        val text: String,
    ) : ExplainSource

    /** Text without a file. */
    data class Text(
        val text: String,
    ) : ExplainSource
}

/** 1-based, inclusive. Columns only for a part of one line (both null otherwise). */
internal data class LineRange(
    val firstLine: Int,
    val lastLine: Int,
    val firstColumn: Int? = null,
    val lastColumn: Int? = null,
) {
    init {
        require((firstColumn == null) == (lastColumn == null)) { "both columns or neither" }
    }
}

/** The longest text (chars) a prompt may carry; the editor item is disabled above it. */
internal const val MAX_PROMPT_TEXT = 100 * 1024

/**
 * Words the prompt Thoreau pastes into a Claude Code session. The prompt is sent as a bracketed paste: an `ESC[201~`
 * inside the text would end the paste and type the rest as keys, Enter included, so [sanitize] runs over the whole
 * prompt.
 */
internal object ExplainPrompt {
    fun of(source: ExplainSource): String =
        sanitize(
            when (source) {
                is ExplainSource.ProjectFile -> {
                    projectFile(source)
                }

                is ExplainSource.OutsideFile -> {
                    val note = source.range?.let { "; ${describe(it)}" }.orEmpty()
                    "Explain what this code from ${source.fileName} (not in the project$note) does:\n\n${source.text}"
                }

                is ExplainSource.Text -> {
                    "Explain the following text:\n\n${source.text}"
                }
            },
        )

    /** `\r\n` and lone `\r` become `\n`; C0 controls except `\n` and `\t`, DEL and C1 controls are removed. */
    fun sanitize(text: String): String =
        text
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .filterNot { (it <= '\u001f' && it != '\n' && it != '\t') || it in '\u007f'..'\u009f' }

    private fun projectFile(source: ExplainSource.ProjectFile): String {
        val path = source.relativePath
        val range = source.range
        if (!source.dirty) {
            return if (range == null) {
                "Explain what $path does and why it exists."
            } else {
                "Explain what the code in $path, ${describe(range)}, does and why it exists."
            }
        }
        val note = if (range == null) "unsaved changes" else "unsaved changes; ${describe(range)} of the editor"
        return "Explain what this code from $path ($note) does and why it exists:\n\n${source.text.orEmpty()}"
    }

    private fun describe(range: LineRange): String =
        when {
            range.firstColumn != null && range.lastColumn != null -> {
                "line ${range.firstLine} (columns ${range.firstColumn}-${range.lastColumn})"
            }

            range.firstLine == range.lastLine -> {
                "line ${range.firstLine}"
            }

            else -> {
                "lines ${range.firstLine}-${range.lastLine}"
            }
        }
}
