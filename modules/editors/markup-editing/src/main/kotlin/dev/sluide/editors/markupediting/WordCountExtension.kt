package dev.sluide.editors.markupediting

import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.WordCounter
import java.nio.file.Path

/**
 * The markup-aware word count of the sources [appliesTo] accepts (ADR 0206, ADR 0211, ADR 0213): each editor counts its
 * words with [counter] instead of the shared word rules, shown in the words item of the status line. Closing the
 * handle restores the default. Also attaches to decrypted confidential views: the count stays local.
 */
class WordCountExtension(
    private val appliesTo: (Path) -> Boolean,
    private val counter: WordCounter,
) : CodeEditorExtension {
    override val attachesToConfidential: Boolean get() = true

    override fun extend(editor: ExtensibleCodeEditor): AutoCloseable? =
        if (appliesTo(editor.file.value)) editor.setWordCounter(counter) else null
}
