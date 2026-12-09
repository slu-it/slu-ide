package dev.sluide.editors.plantuml.engine

/**
 * Whether [text] has a line that starts, after blanks, with `@start` (`@startuml`, `@startmindmap`, …). Fences without
 * one are wrapped in `@startuml`/`@enduml` before they are drawn. PlantUML also needs an `@end…` line to make a block:
 * a text with a `@start…` line but none is drawn as a [Rendering] without diagrams, which callers handle.
 */
internal fun plantUmlBlocks(text: String): Boolean = plantUmlStartLine(text) != null

/** The 1-based number of the first line of [text] that starts a block (see [plantUmlBlocks]), null without one. */
internal fun plantUmlStartLine(text: String): Int? =
    text
        .lineSequence()
        .indexOfFirst { it.trimStart().startsWith("@start") }
        .takeIf { it >= 0 }
        ?.plus(1)
