package dev.sluide.ide

import dev.sluide.barcodes.Barcodes
import dev.sluide.codecs.Codecs
import dev.sluide.coloring.Coloring
import dev.sluide.converting.Converting
import dev.sluide.dockersandbox.AskClaude
import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.core.library.LibraryCodeExtension
import dev.sluide.ide.codeintelligence.CodeIntelligenceWiring
import dev.sluide.ide.find.FindInFilesWiring
import dev.sluide.speech.ReadAloud
import dev.sluide.translation.Translate

/**
 * Registers what the window's code editors share: code intelligence from the window's language servers (ADR 0145) and
 * the [CodeEditorExtensions] of the other features. The order added decides the order of their toolbar and menu items
 * and which key, paste and drop handler goes first (see [CodeEditorExtensions]).
 *
 * Color swatches (ADR 0108, 0109), Codecs (ADR 0112), barcodes (ADR 0174), Converting (ADR 0115); Read Aloud last, so
 * its controls follow the other toolbar items, Markdown's included (ADR 0206).
 */
internal fun WindowServices.registerCodeEditors(
    coloring: Coloring,
    codecs: Codecs,
    converting: Converting,
    translate: Translate,
    barcodes: Barcodes,
    codeIntelligence: CodeIntelligenceWiring,
    findInFiles: FindInFilesWiring,
    askClaude: AskClaude,
    libraryCode: LibraryCodeExtension,
    readAloud: ReadAloud,
) {
    codeIntelligence.register(this)
    register(
        CodeEditorExtensions::class.java,
        CodeEditorExtensions().apply {
            add(coloring.editorExtension)
            add(codecs.editorExtension)
            add(converting.editorExtension)
            add(translate.editorExtension)
            add(barcodes.editorExtension)
            add(codeIntelligence.editorExtension)
            add(findInFiles.editorExtension)
            add(askClaude.editorExtension)
            add(libraryCode)
            codeIntelligence.contributedExtensions.forEach { add(it) }
            add(readAloud.editorExtension)
        },
    )
}
