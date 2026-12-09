package dev.sluide.editors.markupediting

import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.WindowServices
import java.net.URI
import java.nio.file.Path

/** A window that has [extensions] for its code editors, and opens nothing. */
internal fun fileViewHost(extensions: CodeEditorExtensions): FileViewHost =
    object : FileViewHost {
        private val services = WindowServices().apply { register(CodeEditorExtensions::class.java, extensions) }

        override fun openFile(file: Path) = false

        override fun openWebPage(uri: URI) {}

        override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
    }
