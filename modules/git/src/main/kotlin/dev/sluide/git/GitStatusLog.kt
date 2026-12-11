package dev.sluide.git

private val log = System.getLogger(GitStatusService::class.java.name)

/** Where the lines of [GitStatusService] go; replaced in tests. */
internal object GitStatusLog {
    @Volatile
    var sink: (String) -> Unit = { log.log(System.Logger.Level.INFO, it) }

    /** Where the warnings go; replaced in tests. */
    @Volatile
    var warningSink: (String) -> Unit = { log.log(System.Logger.Level.WARNING, it) }

    /** Logging must never break the status: whatever the sink throws is dropped. */
    fun info(message: String) = safely { sink(message) }

    fun warning(message: String) = safely { warningSink(message) }

    private fun safely(logging: () -> Unit) {
        try {
            logging()
        } catch (_: RuntimeException) {
            // Nothing sensible left to do for a failing log.
        }
    }
}
