package dev.sluide.editors.core.code

import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.WindowServices
import dev.sluide.testsupport.LogCapture
import javafx.beans.property.SimpleObjectProperty
import javafx.beans.value.ObservableValue
import javafx.scene.Node
import javafx.scene.control.MenuItem
import javafx.util.Subscription
import java.net.URI
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

/** When a code view is extended by the [CodeEditorExtensions] of its host (ADR 0108), and when the handles close. */
class CodeViewExtensionsTest {
    private val editor = FakeEditor()

    /** What the extensions did, in order. */
    private val events = mutableListOf<String>()

    /** The hosts the view was extended with, which become the editor's `host`. */
    private val attached = mutableListOf<FileViewHost>()
    private val extensions = CodeViewExtensions(editor) { host -> attached += host }

    /** Window extensions that record extending as [name] and closing its handle. */
    private fun recording(name: String) =
        CodeEditorExtensions().apply {
            add { extended ->
                events += "$name extends ${extended.file.value}"
                AutoCloseable { events += "$name closed" }
            }
        }

    /** A host of a window whose services hold [extensions], if any. */
    private fun host(extensions: CodeEditorExtensions?) =
        object : FileViewHost {
            private val services =
                WindowServices().apply { extensions?.let { register(CodeEditorExtensions::class.java, it) } }

            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
        }

    @Test
    fun `the first host with the service extends the view, later hosts change nothing`() {
        val first = host(recording("first"))
        extensions.attach(first)
        extensions.attach(host(recording("second")))

        assertEquals(listOf("first extends a.py"), events)
        assertEquals(listOf<FileViewHost>(first), attached, "the editor's host")
    }

    @Test
    fun `no host and a host without the service do not count as the first`() {
        extensions.attach(null)
        extensions.attach(host(null))
        assertEquals(emptyList(), events)
        assertEquals(emptyList<FileViewHost>(), attached)

        val window = host(recording("window"))
        extensions.attach(window)

        assertEquals(listOf("window extends a.py"), events)
        assertEquals(listOf<FileViewHost>(window), attached)
    }

    @Test
    fun `a confidential editor gets only the extensions that attach to confidential content`() {
        val window =
            CodeEditorExtensions().apply {
                add { extended ->
                    events += "plain extends ${extended.file.value}"
                    null
                }
                add(
                    object : CodeEditorExtension {
                        override val attachesToConfidential = true

                        override fun extend(editor: ExtensibleCodeEditor): AutoCloseable? {
                            events += "opted in extends ${editor.file.value}"
                            return null
                        }
                    },
                )
            }
        val confidential = CodeViewExtensions(editor, confidential = true) { host -> attached += host }

        confidential.attach(host(window))
        extensions.attach(host(window))

        assertEquals(listOf("opted in extends a.py", "plain extends a.py", "opted in extends a.py"), events)
    }

    @Test
    fun `an extension that throws is logged and skipped, the others still extend and close`() {
        val window =
            CodeEditorExtensions().apply {
                add(CodeEditorExtension { error("broken") })
                add { AutoCloseable { events += "second closed" } }
            }
        val logged = logged { extensions.attach(host(window)) }

        extensions.dispose()

        assertEquals(listOf("SEVERE Could not extend the code editor of a.py"), logged)
        assertEquals(listOf("second closed"), events)
    }

    @Test
    fun `the handles are closed on dispose, one failing to close does not keep the others open`() {
        val window =
            CodeEditorExtensions().apply {
                add { AutoCloseable { events += "first closed" } }
                add { AutoCloseable { error("cannot close") } }
                add { null }
                add { AutoCloseable { events += "fourth closed" } }
            }
        extensions.attach(host(window))
        assertEquals(emptyList(), events)

        val logged = logged { extensions.dispose() }

        assertEquals(listOf("first closed", "fourth closed"), events)
        assertEquals(listOf("SEVERE Could not close an extension of the code editor of a.py"), logged)
    }

    @Test
    fun `a disposed view is not extended any more`() {
        extensions.dispose()

        extensions.attach(host(recording("window")))

        assertEquals(emptyList(), events)
        assertEquals(emptyList<FileViewHost>(), attached)
    }

    @Test
    fun `a handle added to a live view is closed on dispose, not before`() {
        extensions.closeOnDispose(AutoCloseable { events += "viewer closed" })
        assertEquals(emptyList(), events)

        extensions.dispose()

        assertEquals(listOf("viewer closed"), events)
    }

    @Test
    fun `a handle added after the view was disposed is closed at once`() {
        extensions.dispose()

        extensions.closeOnDispose(AutoCloseable { events += "late closed" })

        assertEquals(listOf("late closed"), events)
    }

    /** The records logged by [CodeViewExtensions] while [action] runs, as level and message. */
    private fun logged(action: () -> Unit): List<String> =
        LogCapture(CodeViewExtensions::class.java.name).use { log ->
            action()
            log.lines.map { (level, message) -> "$level $message" }
        }

    private class FakeEditor : ExtensibleCodeEditor {
        override val file: ObservableValue<Path> = SimpleObjectProperty(Path.of("a.py"))
        override val lineCount = 1
        override val shownLines = IntRange.EMPTY

        override fun lineText(line: Int) = ""

        override fun onShownLinesChanged(action: () -> Unit) = Subscription.EMPTY

        override fun addContextMenuItems(items: (EditorMenuTarget) -> List<MenuItem>) {}

        override fun addGutterColumn(
            width: Double,
            column: (paragraph: Int) -> Node?,
        ) {}

        override fun refreshGutter() {}
    }
}
