package dev.sluide.texttypes.rules

import dev.sluide.texttypes.TextTypeSource

/** The detector's own rules, one source per group of types (ADR 0187). */
internal object BuiltInRules {
    val all: List<TextTypeSource> =
        listOf(
            ShebangRule,
            MarkupRule,
            MarkdownRule,
            AsciidocRule,
            MermaidRule,
            PlantUmlRule,
            DiffRule,
            SqlRule,
            BicepRule,
            CssRule,
            JvmRules,
            ScriptRules,
        )
}
