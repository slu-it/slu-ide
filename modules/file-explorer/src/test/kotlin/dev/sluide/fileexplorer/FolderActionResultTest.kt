package dev.sluide.fileexplorer

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FolderActionResultTest {
    @Test
    fun `none and NONE change nothing, none keeps its note`() {
        assertFalse(FolderActionResult.NONE.changesTree)
        assertNull(FolderActionResult.NONE.open)
        assertNull(FolderActionResult.NONE.note)
        val noted = FolderActionResult.none("Nothing to do")
        assertFalse(noted.changesTree)
        assertNull(noted.open)
        assertEquals("Nothing to do", noted.note)
    }

    @Test
    fun `a normal result changes the tree, with or without a file`() {
        val file = Path.of("/project/a.txt")
        assertEquals(
            FolderActionResult(file, "Made it").let {
                Triple(it.open, it.note, it.changesTree)
            },
            Triple(file, "Made it", true),
        )
        assertTrue(FolderActionResult(null).changesTree)
    }
}
