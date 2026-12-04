package dev.sluide.dockersandbox.ask

import dev.sluide.dockersandbox.CommitQuestion
import dev.sluide.dockersandbox.QuestionCommit

/** What an "Explain" request is about; [ExplainPrompt.of] turns it into the prompt. */
internal sealed interface ExplainSource {
    /** A saved file inside the project folder: reference only, unless dirty. [prose]: a text file, not code. */
    data class ProjectFile(
        val relativePath: String,
        val range: LineRange?,
        val text: String?,
        val dirty: Boolean,
        val prose: Boolean = false,
    ) : ExplainSource

    /**
     * A file the sandbox cannot see (scratch, library source, outside the project or project unknown). [prose]: a text
     * file, not code.
     */
    data class OutsideFile(
        val fileName: String,
        val range: LineRange?,
        val text: String,
        val prose: Boolean = false,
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

/** The longest text (chars) a prompt may carry, and the longest commit prompt; the item is disabled above it. */
internal const val MAX_PROMPT_TEXT = 100 * 1024

/**
 * Words the prompt Thoreau pastes into a Claude Code session. The prompt is sent as a bracketed paste: an `ESC[201~`
 * inside the text would end the paste and type the rest as keys, Enter included, so [sanitize] runs over the whole
 * prompt.
 */
internal object ExplainPrompt {
    private const val MERGE_NOTE = " It is a merge commit: compare it with its first parent."

    fun of(source: ExplainSource): String =
        sanitize(
            when (source) {
                is ExplainSource.ProjectFile -> {
                    projectFile(source)
                }

                is ExplainSource.OutsideFile -> {
                    val note = source.range?.let { "; ${describe(it)}" }.orEmpty()
                    val (noun, verb) = if (source.prose) "text" to "says" else "code" to "does"
                    "Explain what this $noun from ${source.fileName} (not in the project$note) $verb:\n\n${source.text}"
                }

                is ExplainSource.Text -> {
                    "Explain the following text:\n\n${source.text}"
                }
            },
        )

    /**
     * The prompt for [question]; [repositoryPath] is the repository's path below the project folder, empty when it is
     * the project folder. Claude reads the commit with git, so the prompt names only the hash and the file.
     */
    fun ofCommit(
        question: CommitQuestion,
        repositoryPath: String,
    ): String {
        fun inRepository(path: String) = if (repositoryPath.isEmpty()) path else "$repositoryPath/$path"
        if (question.commits.size > 1) return sanitize(severalCommits(question.commits, repositoryPath))
        val first = question.commits.first()
        val subject = subjectOf(first)
        val file = question.file
        val words =
            if (file == null) {
                val where = if (repositoryPath.isEmpty()) "" else " of the repository in $repositoryPath"
                "Explain commit ${first.hash}$subject$where: what it changes and why."
            } else {
                val renamed = question.oldPath?.let { " (renamed from ${inRepository(it)})" }.orEmpty()
                "Explain the changes commit ${first.hash}$subject made to ${inRepository(file)}$renamed: " +
                    "what they do and why."
            }
        return sanitize(if (first.merge) "$words$MERGE_NOTE" else words)
    }

    private fun severalCommits(
        commits: List<QuestionCommit>,
        repositoryPath: String,
    ): String {
        val where = if (repositoryPath.isEmpty()) "" else " of the repository in $repositoryPath"
        val lines =
            commits.asReversed().joinToString("\n") {
                val merge = if (it.merge) " (merge commit: compare it with its first parent)" else ""
                "- ${it.hash}${subjectOf(it)}$merge"
            }
        return "Explain these ${commits.size} commits$where, oldest first: what each changes, " +
            "how they fit together and why.\n\n$lines"
    }

    private fun subjectOf(commit: QuestionCommit) = if (commit.subject.isBlank()) "" else " (\"${commit.subject}\")"

    /** `\r\n` and lone `\r` become `\n`; C0 controls except `\n` and `\t`, DEL and C1 controls are removed. */
    fun sanitize(text: String): String =
        text
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .filterNot { (it <= '\u001f' && it != '\n' && it != '\t') || it in '\u007f'..'\u009f' }

    private fun projectFile(source: ExplainSource.ProjectFile): String {
        val path = source.relativePath
        val range = source.range
        val noun = if (source.prose) "text" else "code"
        val question = if (source.prose) "says and what it is for" else "does and why it exists"
        if (!source.dirty) {
            return if (range == null) {
                "Explain what $path $question."
            } else {
                "Explain what the $noun in $path, ${describe(range)}, $question."
            }
        }
        val note = if (range == null) "unsaved changes" else "unsaved changes; ${describe(range)} of the editor"
        return "Explain what this $noun from $path ($note) $question:\n\n${source.text.orEmpty()}"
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
