package dev.sluide.loginshell

import kotlin.test.Test
import kotlin.test.assertEquals

/** The command line of the user's login shell. */
class LoginShellCommandTest {
    @Test
    fun `the user's shell is SHELL, or bash if it is unset or blank`() {
        assertEquals("/bin/zsh", userShell(mapOf("SHELL" to "/bin/zsh")))
        assertEquals("/bin/bash", userShell(mapOf()))
        assertEquals("/bin/bash", userShell(mapOf("SHELL" to " ")))
    }

    @Test
    fun `a command runs in an interactive login shell, so that it reads the startup files of a terminal tab`() {
        assertEquals(
            listOf("/bin/bash", "-l", "-i", "-c", "sbx env run"),
            loginShellRunning("sbx env run", mapOf("SHELL" to "")),
        )
        assertEquals(
            listOf("/bin/zsh", "-l", "-i", "-c", "sbx env run"),
            loginShellRunning("sbx env run", mapOf("SHELL" to "/bin/zsh")),
        )
    }
}
