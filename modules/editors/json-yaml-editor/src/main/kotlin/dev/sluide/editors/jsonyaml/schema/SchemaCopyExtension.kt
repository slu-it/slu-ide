package dev.sluide.editors.jsonyaml.schema

import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.code.banner
import javafx.beans.property.SimpleStringProperty
import javafx.scene.Node

/**
 * Opens the copies of Open Schema read-only (ADR 0200): the code editor of every file under the folder of [copies] is
 * locked ([ExtensibleCodeEditor.readOnlyLock]) and shows the banner "A copy of the JSON Schema for <name>. Read-only."
 * The file is classified again when it moves. FX thread.
 */
internal class SchemaCopyExtension(
    private val copies: SchemaCopies,
    private val banner: (String) -> Node = { message ->
        banner(SimpleStringProperty(message)).apply { styleClass += "generated-banner" }
    },
) : CodeEditorExtension {
    override fun extend(editor: ExtensibleCodeEditor): AutoCloseable = Binding(editor)

    /** One editor's lock and banner. */
    private inner class Binding(
        private val editor: ExtensibleCodeEditor,
    ) : AutoCloseable {
        private var lock: AutoCloseable? = null
        private var bannerHandle: AutoCloseable? = null

        // Subscribing already calls update once, which takes the first state.
        private val subscription = editor.file.subscribe { _ -> update() }

        private fun update() {
            val file = editor.file.value
            if (copies.holds(file)) {
                if (lock == null) lock = editor.readOnlyLock()
                if (bannerHandle == null) {
                    bannerHandle =
                        editor.addBanner(banner("A copy of the JSON Schema for ${copies.nameOf(file)}. Read-only."))
                }
            } else {
                release()
            }
        }

        private fun release() {
            lock?.close()
            lock = null
            bannerHandle?.close()
            bannerHandle = null
        }

        override fun close() {
            subscription.unsubscribe()
            release()
        }
    }
}
