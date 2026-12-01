package dev.sluide.ide

import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.ide.editors.AllHighlighters

/** The registry of every module's languages, for the windows under test (see [AllHighlighters]). */
internal object TestHighlighters {
    val registry: SyntaxHighlighters get() = AllHighlighters.registry
}
