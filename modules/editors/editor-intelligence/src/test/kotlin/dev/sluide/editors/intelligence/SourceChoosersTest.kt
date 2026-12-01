package dev.sluide.editors.intelligence

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class SourceChoosersTest {
    private val choices =
        listOf("GitHub Workflow", "package.json", "Deployment (apps/v1)", "Dockerfile").map { SourceChoice(it, null) }

    @Test
    fun `a blank query keeps every choice in order`() {
        assertEquals(listOf(0, 1, 2, 3), matchingChoices(choices, ""))
        assertEquals(listOf(0, 1, 2, 3), matchingChoices(choices, "  "))
    }

    @Test
    fun `a query is a case-insensitive substring of the label`() {
        assertEquals(listOf(0), matchingChoices(choices, "work"))
        assertEquals(listOf(0), matchingChoices(choices, "WORKFLOW"))
        assertEquals(listOf(1), matchingChoices(choices, "ge.j"))
        assertEquals(listOf(2, 3), matchingChoices(choices, "d"))
    }

    @Test
    fun `a query that matches no label gives nothing, and only the label counts`() {
        assertEquals(emptyList(), matchingChoices(listOf(SourceChoice("a", "workflow")), "work"))
        assertEquals(emptyList(), matchingChoices(choices, "xyz"))
    }
}
