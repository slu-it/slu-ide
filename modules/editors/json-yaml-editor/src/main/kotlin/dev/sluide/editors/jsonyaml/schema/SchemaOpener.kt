package dev.sluide.editors.jsonyaml.schema

import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import javafx.application.Platform
import java.io.IOException
import java.nio.file.Path

private val log = System.getLogger(SchemaOpener::class.java.name)

/**
 * Open Schema (ADR 0200): shows the text of a schema in a tab. A schema file the document names is opened itself, it
 * is the user's file. A bundled or downloaded schema is written to [copies] first, read and written off the FX thread
 * ([background]), and the copy opens through [open] on the FX thread ([onFx]); [reload] is told before, so that a tab
 * that shows the copy already reads it again. [open] and [reload] run on the FX thread.
 */
internal class SchemaOpener(
    private val store: SchemaStore,
    private val copies: SchemaCopies,
    private val open: (Path) -> Unit,
    private val reload: (Path) -> Unit,
    private val onFx: (Runnable) -> Unit = { Platform.runLater(it) },
    private val background: (Runnable) -> Unit = { Thread.startVirtualThread(it) },
) {
    /** Opens [ref]; FX thread. A schema that cannot be read or copied opens nothing. */
    fun open(ref: SchemaRef) {
        val file = store.localFile(ref)
        if (file != null) {
            open.invoke(file)
            return
        }
        background {
            val copy =
                try {
                    store.text(ref)?.let { copies.write(ref.name, it) }
                } catch (e: IOException) {
                    log.log(System.Logger.Level.WARNING, "Could not copy the schema ${ref.name}", e)
                    null
                }
            if (copy != null) {
                onFx {
                    reload(copy)
                    open.invoke(copy)
                }
            }
        }
    }
}
