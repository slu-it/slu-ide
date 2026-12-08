package dev.sluide.editors.core

import kotlin.test.Test
import kotlin.test.assertEquals

/** The arithmetic of [fixedWidth] and [cutAtWidth]; what they measure needs a scene ([ToolbarLabelsUiTest]). */
class ToolbarLabelsTest {
    @Test
    fun `the width is the widest text and the rest, plus 1 px for snapping, rounded up`() {
        assertEquals(36.0, toolbarLabelWidth(listOf(10.2, 30.5, 20.0), 4.0))
    }
}
