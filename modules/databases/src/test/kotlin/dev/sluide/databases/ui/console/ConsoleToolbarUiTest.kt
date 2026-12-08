package dev.sluide.databases.ui.console

import dev.sluide.databases.connect.ConnectionConfig
import dev.sluide.databases.connect.DatabaseKind
import dev.sluide.databases.ui.ConnectionEntry
import dev.sluide.databases.ui.ModelFixture
import dev.sluide.editors.core.ToolbarGroup
import javafx.beans.property.SimpleStringProperty
import javafx.geometry.Insets
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Label
import javafx.scene.layout.StackPane
import javafx.scene.text.Font
import javafx.scene.text.Text
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.util.concurrent.Callable
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The console toolbar's feature groups and its schema label in a scene (ADR 0207). Needs a display. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class ConsoleToolbarUiTest {
    @TempDir
    lateinit var dir: Path

    private val schema = SimpleStringProperty("")
    private lateinit var toolbar: ConsoleToolbar

    @Start
    fun start(stage: Stage) {
        val config = ConnectionConfig("c1", "c", DatabaseKind.POSTGRESQL)
        val actions = ConsoleActions({}, {}, {}, {}, {})
        toolbar =
            ConsoleToolbar(ConnectionEntry(config, "key"), ModelFixture(dir).model, actions, defaultSchema = schema)
        stage.scene = Scene(StackPane(toolbar.node), 900.0, 100.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get()

    private fun Node.inside(group: Node) = generateSequence(this) { it.parent }.any { it === group }

    @Test
    fun `the leading groups are Run and Cancel, the transaction controls and History, the schema trails`() {
        fx {
            val bar = toolbar.node
            assertEquals(listOf(true, true, true), bar.leading.map { it is ToolbarGroup })
            assertEquals(listOf(true), bar.trailing.map { it is ToolbarGroup })
            val (execute, transaction, history) = bar.leading
            assertEquals(listOf(true, true), listOf(toolbar.run, toolbar.cancel).map { it.inside(execute) })
            val mode = listOf(toolbar.auto, toolbar.manual, toolbar.commit, toolbar.rollback)
            assertEquals(listOf(true, true, true, true), mode.map { it.inside(transaction) })
            assertTrue(toolbar.history.inside(history))
            assertTrue(bar.lookup(".console-schema")!!.inside(bar.trailing.single()))
        }
    }

    @Test
    fun `an empty schema takes no room`() {
        fx {
            schema.set("")
            assertFalse(toolbar.node.lookup(".console-schema").isManaged)
            schema.set("public")
            assertTrue(toolbar.node.lookup(".console-schema").isManaged)
        }
    }

    @Test
    fun `a schema name of any length leaves the toolbar's width and shows in full in a tooltip`() {
        fx {
            schema.set("x")
            val width = toolbar.node.prefWidth(-1.0)
            val long = "a_schema_name_much_longer_than_any_regular_one_in_this_toolbar"
            schema.set(long)
            val label = toolbar.node.lookup(".console-schema") as Label
            assertEquals(width, toolbar.node.prefWidth(-1.0))
            assertEquals(long, label.tooltip.text)
            assertEquals(0.0, label.minWidth)
        }
    }

    @Test
    fun `the schema label is as wide as the widest schema in its font with its padding, and follows both`() {
        fx {
            val label = toolbar.node.lookup(".console-schema") as Label

            fun widest() = ceil(Text("information_schema").apply { font = label.font }.layoutBounds.width)
            label.padding = Insets(0.0, 20.0, 0.0, 10.0)
            assertEquals(widest() + 30, label.prefWidth)
            label.font = Font.font(30.0)
            assertEquals(widest() + 30, label.prefWidth)
        }
    }

    @Test
    fun `the schema label has a tooltip only while it has a text, the same one for every text`() {
        fx {
            val label = toolbar.node.lookup(".console-schema") as Label
            schema.set("")
            assertNull(label.tooltip)
            schema.set("one")
            val tip = assertNotNull(label.tooltip)
            schema.set("two")
            assertSame(tip, label.tooltip)
            schema.set(null)
            assertNull(label.tooltip)
            schema.set("two")
            schema.set("")
            assertNull(label.tooltip)
        }
    }

    @Test
    fun `closing the console lets go of the schema label's bindings`() {
        fx {
            val label = toolbar.node.lookup(".console-schema") as Label
            toolbar.dispose()
            assertFalse(label.managedProperty().isBound)
            assertFalse(label.visibleProperty().isBound)
            assertFalse(label.textProperty().isBound)
        }
    }
}
