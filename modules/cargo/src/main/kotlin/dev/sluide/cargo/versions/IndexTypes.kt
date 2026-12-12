package dev.sluide.cargo.versions

import java.io.Closeable
import java.io.InputStream
import java.net.URI

/** One published version of a crate in the crates.io index. */
data class IndexVersion(
    val version: String,
    val yanked: Boolean,
)

/** What the crates.io index answered for one crate. */
sealed interface IndexAnswer {
    /** The crate's versions, in the index's order (oldest first). */
    data class Found(
        val versions: List<IndexVersion>,
    ) : IndexAnswer

    /** The index has no such crate (HTTP 404): it is not on crates.io. */
    data object Unknown : IndexAnswer

    /** The crate could not be checked; [message] names the host at most, never a full URL. */
    data class Failed(
        val message: String,
    ) : IndexAnswer
}

/** An HTTP answer: the status and the body, closed with the response. */
class IndexResponse(
    val status: Int,
    val body: InputStream,
    private val onClose: () -> Unit = {},
) : Closeable {
    override fun close() {
        try {
            body.close()
        } finally {
            onClose()
        }
    }
}

/** The seam for requests to the index: one blocking GET; throws [java.io.IOException] when it cannot be answered. */
fun interface IndexFetch {
    fun fetch(uri: URI): IndexResponse
}
