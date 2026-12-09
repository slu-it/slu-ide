package dev.sluide.ide.files

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class WindowTextFileActionTest {
    private val file = Path.of("/p/notes.md")
    private val reads = mutableListOf<Path>()
    private val errors = mutableListOf<String>()
    private val saves = mutableListOf<Path>()
    private val asked = mutableListOf<Path>()

    private fun readAloud(
        dirty: Boolean,
        choice: UnsavedChoice = UnsavedChoice.CANCEL,
        saved: Boolean = true,
        readError: String? = null,
    ) = WindowTextFileAction(
        TextToolLabels.READ_ALOUD,
        { f, onError ->
            reads.add(f)
            readError?.let(onError)
        },
        { dirty },
        { f ->
            saves.add(f)
            saved
        },
        { f ->
            asked.add(f)
            choice
        },
        { errors += it },
    )

    @ParameterizedTest
    @CsvSource(
        "a.txt,true",
        "A.TXT,true",
        "notes.md,true",
        "notes.markdown,true",
        "README.MD,true",
        "key.asc,false",
        "a.kt,false",
        "txt,false",
        "a.md.bak,false",
        "guide.adoc,false",
        "guide.asciidoc,false",
        "GUIDE.ADOC,false",
    )
    fun `Read Aloud applies to txt and md files by name, ignoring case, and leaves AsciiDoc out`(
        name: String,
        applies: Boolean,
    ) {
        assertEquals(applies, readAloud(false).action.appliesTo(Path.of("/p/$name")))
    }

    @ParameterizedTest
    @CsvSource(
        "a.txt,true",
        "notes.md,true",
        "notes.markdown,true",
        "guide.adoc,true",
        "guide.asciidoc,true",
        "GUIDE.ADOC,true",
        "Guide.AsciiDoc,true",
        "key.asc,false",
        "a.adoc.bak,false",
        "a.kt,false",
    )
    fun `Translate applies to txt, md and AsciiDoc files by name, ignoring case`(
        name: String,
        applies: Boolean,
    ) {
        val translate =
            WindowTextFileAction(
                TextToolLabels.TRANSLATE,
                { _, _ -> },
                { false },
                { true },
                { UnsavedChoice.CANCEL },
                {},
            )
        assertEquals(applies, translate.action.appliesTo(Path.of("/p/$name")))
    }

    @Test
    fun `each tool names its action and reads through its own function`() {
        val translated = mutableListOf<Path>()
        val translate =
            WindowTextFileAction(
                TextToolLabels.TRANSLATE,
                { f, _ -> translated.add(f) },
                { false },
                { true },
                { UnsavedChoice.CANCEL },
                {},
            )

        assertEquals("Read Aloud", readAloud(false).action.label)
        assertEquals("Translate", translate.action.label)
        translate.perform(file)
        assertEquals(listOf(file), translated)
        assertEquals(emptyList(), reads)
    }

    @Test
    fun `the explorer action carries the tool's icon and performs the same read`() {
        val action = readAloud(dirty = false).action

        assertSame(TextToolLabels.READ_ALOUD.icon, action.icon)
        action.perform(file)
        assertEquals(listOf(file), reads)
    }

    @Test
    fun `a clean file is read without a question`() {
        readAloud(dirty = false).perform(file)

        assertEquals(listOf(file), reads)
        assertEquals(emptyList(), asked)
    }

    @Test
    fun `Save and Read Aloud saves, then reads`() {
        readAloud(dirty = true, UnsavedChoice.SAVE_AND_USE).perform(file)

        assertEquals(listOf(file), saves)
        assertEquals(listOf(file), reads)
    }

    @Test
    fun `a failed save reads nothing`() {
        readAloud(dirty = true, UnsavedChoice.SAVE_AND_USE, saved = false).perform(file)

        assertEquals(listOf(file), saves)
        assertEquals(emptyList(), reads)
    }

    @Test
    fun `Read Saved Version reads without saving`() {
        readAloud(dirty = true, UnsavedChoice.USE_SAVED).perform(file)

        assertEquals(emptyList(), saves)
        assertEquals(listOf(file), reads)
    }

    @Test
    fun `Cancel neither saves nor reads`() {
        readAloud(dirty = true, UnsavedChoice.CANCEL).perform(file)

        assertEquals(listOf(file), asked)
        assertEquals(emptyList(), saves)
        assertEquals(emptyList(), reads)
    }

    @Test
    fun `a read error goes to the error dialog`() {
        readAloud(dirty = false, readError = "too big").perform(file)

        assertEquals(listOf("too big"), errors)
    }
}
