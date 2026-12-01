package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Java properties files (`.properties`, also `gradle.properties`); lines are commented out with `#`. */
@Component
class PropertiesFileViewer : CodeFileViewer(setOf("properties"), RSyntaxHighlighter.properties, CommentSyntax.HASH)
