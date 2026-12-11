package dev.sluide.editors.preview

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScriptsSwitchTest {
    private val flag = mutableListOf<Boolean>()
    private val deferred = mutableListOf<Runnable>()
    private var rerenders = 0

    private fun switch(
        offersScripts: Boolean = true,
        confirm: () -> Boolean = { true },
    ) = ScriptsSwitch(offersScripts, { flag += it }, confirm, { rerenders++ }, { deferred += it })

    @Test
    fun `scripts stay off for a preview that offers them and run for one that does not`() {
        switch(offersScripts = true)
        switch(offersScripts = false)

        assertEquals(listOf(false, true), flag)
    }

    @Test
    fun `a confirmed switch turns scripts on and renders again`() {
        val switch = switch()

        switch.allowed.set(true)

        assertEquals(listOf(false, true), flag)
        assertEquals(1, rerenders)
        assertTrue(switch.allowed.get())
    }

    @Test
    fun `a refused switch keeps scripts off and goes back off later without rendering`() {
        val switch = switch(confirm = { false })

        switch.allowed.set(true)
        assertEquals(listOf(false), flag)
        assertEquals(1, deferred.size, "taking the switch back is deferred")
        deferred.single().run()

        assertFalse(switch.allowed.get())
        assertEquals(listOf(false), flag)
        assertEquals(0, rerenders)
    }

    @Test
    fun `turning the switch back off turns scripts off without asking and renders again`() {
        var asked = 0
        val switch = switch(confirm = { asked++ == 0 })
        switch.allowed.set(true)

        switch.allowed.set(false)

        assertEquals(listOf(false, true, false), flag)
        assertEquals(2, rerenders)
        assertEquals(1, asked, "only turning on asks")
    }

    @Test
    fun `a preview without scripts ignores the switch`() {
        val switch = switch(offersScripts = false, confirm = { error("asked") })

        switch.allowed.set(true)
        switch.allowed.set(false)

        assertEquals(listOf(true), flag)
        assertEquals(0, rerenders)
    }
}
