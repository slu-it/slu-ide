package dev.sluide.editors.plantuml

import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.syntaxHighlighters

/** The registry of the core languages and PlantUML, built the way Spring builds it. */
internal object TestHighlighters {
    val registry: SyntaxHighlighters by lazy { syntaxHighlighters("dev.sluide.editors.plantuml.highlight") }
}
