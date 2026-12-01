package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/**
 * Shows Groovy sources and Gradle's Groovy DSL scripts (`.groovy`, `.gradle`) with syntax highlighting, and Jenkins'
 * pipelines (`Jenkinsfile`, `Jenkinsfile.prod`).
 */
@Component
class GroovyFileViewer :
    CodeFileViewer(
        setOf("groovy", "gradle"),
        RSyntaxHighlighter.groovy,
        CommentSyntax.SLASHES,
        names = setOf("jenkinsfile"),
        namePatterns = listOf(Regex("""jenkinsfile\..+""")),
    )
