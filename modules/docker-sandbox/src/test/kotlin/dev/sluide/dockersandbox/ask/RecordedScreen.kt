package dev.sluide.dockersandbox.ask

/** One dump of a recording in `src/test/resources/claude-code` (see its README): the screen with title and mode. */
internal class RecordedScreen(
    val label: String,
    val title: String,
    val bracketedPaste: Boolean,
    val lines: List<String>,
)

/** The dumps of `claude-code/<file>.screens.txt`, in order. */
internal fun recordedScreens(file: String): List<RecordedScreen> {
    val text = checkNotNull(RecordedScreen::class.java.getResource("/claude-code/$file.screens.txt")).readText()
    val header = Regex("""^=== (.*?)  \[title='(.*)' bp=(True|False)] @[\d.]+s ===$""")
    val blocks = mutableListOf<RecordedScreen>()
    var head: MatchResult? = null
    var lines = mutableListOf<String>()

    fun close() {
        head?.let { blocks += RecordedScreen(it.groupValues[1], it.groupValues[2], it.groupValues[3] == "True", lines) }
    }
    for (line in text.split("\n")) {
        val m = header.matchEntire(line)
        if (m != null) {
            close()
            head = m
            lines = mutableListOf()
        } else {
            lines.add(line)
        }
    }
    close()
    return blocks
}

/** The dump labelled [label] in `claude-code/<file>.screens.txt`. */
internal fun recordedScreen(
    file: String,
    label: String,
): RecordedScreen = recordedScreens(file).single { it.label == label }
