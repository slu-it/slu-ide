package dev.sluide.editors.pem

import dev.sluide.editors.preview.LiveUpdate
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PemPreviewTest {
    // A block that cannot be read: its page does not depend on today's date.
    private val unreadable = "-----BEGIN CERTIFICATE-----\nbm9wZQ==\n-----END CERTIFICATE-----\n"

    @Test
    fun `a live build on another thread gives the page load would show`() {
        val pool = Executors.newSingleThreadExecutor()
        try {
            val built =
                pool
                    .submit(Callable { PemPreview.build(unreadable, Path.of("a.pem"), true, Path.of("."), null) })
                    .get()

            assertEquals(PemRenderer.render(unreadable, true), built.html)
            assertEquals(LiveUpdate.RELOAD, PemPreview.liveUpdate)
            assertNull(built.problem)
            assertTrue(built.body.contains("Cannot be read"))
            val other = PemPreview.build("", Path.of("b.pem"), false, Path.of("."), null)
            assertEquals(other.frame, built.frame)
        } finally {
            pool.shutdown()
        }
    }
}
