package dev.sluide.editors.preview

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UpdateRollbackTest {
    private val rollback = UpdateRollback()

    @Test
    fun `gives back the text shown before the last update`() {
        rollback.updating("first")
        rollback.updating("second")

        assertEquals("second", rollback.text)
    }

    @Test
    fun `forgets the text when the view shows nothing`() {
        rollback.updating("decrypted")

        rollback.clear()

        assertNull(rollback.text)
    }
}
