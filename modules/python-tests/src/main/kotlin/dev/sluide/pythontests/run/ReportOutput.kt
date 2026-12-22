package dev.sluide.pythontests.run

import tools.jackson.databind.JsonNode

/**
 * The output of a test as the Tests tab shows it, from its `finished` event: the failures' texts, its subtests, then
 * its captured sections with their titles; empty for none.
 */
internal fun testOutput(event: JsonNode): String {
    val failures = event.items("failures").mapNotNull { it.text("text") }
    val subtests = event.items("subtests").mapNotNull(::subtestOutput)
    val sections = event.items("output").mapNotNull(::sectionOutput)
    return (failures + subtests + sections).map { it.trimEnd('\n') }.joinToString("\n\n")
}

private fun subtestOutput(subtest: JsonNode): String? {
    val label = subtest.text("label") ?: return null
    val text = subtest.text("text")?.ifEmpty { null }
    val sections = subtest.items("output").mapNotNull(::sectionOutput)
    val head = "subtest $label: ${subtest.text("outcome").orEmpty()}"
    return (listOfNotNull(head, text) + sections).joinToString("\n") { it.trimEnd('\n') }
}

private fun sectionOutput(section: JsonNode): String? {
    val title = section.text("title") ?: return null
    return "--- $title ---\n${section.text("text").orEmpty()}".trimEnd('\n')
}
