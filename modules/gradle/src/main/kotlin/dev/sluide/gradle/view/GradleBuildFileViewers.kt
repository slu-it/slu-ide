package dev.sluide.gradle.view

import dev.sluide.editors.core.CodeEditors
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.NamedFileViewer
import dev.sluide.editors.core.SourceFileViewer
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.isTextFile
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path

/**
 * Shows a build file of one name as source beside the build's tasks and their runs ([GradleFileView], ADR 0085). The
 * name match beats the extension viewers (Kotlin for `.kts`, Groovy for `.gradle`).
 */
abstract class GradleBuildFileViewer internal constructor(
    fileName: String,
    final override val sourceHighlighter: SyntaxHighlighter,
) : SourceFileViewer,
    NamedFileViewer {
    final override val fileNames: Set<String> = setOf(fileName)

    final override fun canOpen(file: Path): Boolean {
        val name = file.fileName?.toString() ?: return false
        return fileNames.any { it.equals(name, ignoreCase = true) } && Files.isReadable(file) && isTextFile(file)
    }

    final override fun open(file: Path): FileView =
        GradleFileView(file, CodeEditors.open(file, sourceHighlighter, "//", "/*" to "*/"))
}

/** `build.gradle.kts`, highlighted as Kotlin. */
@Component
class GradleKotlinFileViewer : GradleBuildFileViewer("build.gradle.kts", CoreHighlighters.kotlin)

/** `build.gradle`, highlighted as Groovy. */
@Component
class GradleGroovyFileViewer : GradleBuildFileViewer("build.gradle", CoreHighlighters.groovy)
