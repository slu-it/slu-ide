package dev.sluide.encryptedfiles.ui

import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WrappingToolbar
import org.junit.jupiter.api.Assertions.assertTrue

/**
 * Which of the [styleClasses] each group of the toolbar holds, leading groups then trailing ones (ADR 0207); every
 * entry of the toolbar must be a [ToolbarGroup].
 */
internal fun WrappingToolbar.groupContents(vararg styleClasses: String): List<List<String>> =
    (leading + trailing).map { group ->
        assertTrue(group is ToolbarGroup, "$group is no ToolbarGroup")
        styleClasses.filter { group.lookup(".$it") != null }
    }
