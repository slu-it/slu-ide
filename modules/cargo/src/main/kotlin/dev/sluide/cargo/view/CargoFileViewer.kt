package dev.sluide.cargo.view

import dev.sluide.editors.core.CodeEditors
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.NamedFileViewer
import dev.sluide.editors.core.SourceFileViewer
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.isTextFile
import dev.sluide.rustcommon.CARGO_TOML
import org.springframework.stereotype.Component
import java.nio.file.Path

/**
 * Shows `Cargo.toml` as TOML source beside the workspace's packages and their runs ([CargoFileView]): exactly that name,
 * the only one cargo reads. The name match beats the TOML viewer's `.toml` extension; `Cargo.lock` stays TOML.
 */
@Component
class CargoFileViewer :
    SourceFileViewer,
    NamedFileViewer {
    override val sourceHighlighter: SyntaxHighlighter = CoreHighlighters.toml

    override val fileNames: Set<String> = setOf(CARGO_TOML)

    // Only the exact name, the one cargo reads. isTextFile reads the file: an unreadable or missing one is no text file.
    override fun canOpen(file: Path): Boolean = file.fileName?.toString() in fileNames && isTextFile(file)

    override fun open(file: Path): FileView = CargoFileView(file, CodeEditors.open(file, sourceHighlighter, "#", null))
}
