package dev.sluide.editors.simple.ignore

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.code.CodeViewDriver
import dev.sluide.editors.core.code.GUTTER_STYLE
import dev.sluide.editors.core.code.codeView
import dev.sluide.editors.core.code.isCodeView
import dev.sluide.editors.simple.IgnoreFileEffects
import dev.sluide.editors.simple.IgnoreLineEffect
import dev.sluide.editors.simple.IgnoreRuleEffects
import dev.sluide.editors.simple.languages.IgnoreFileViewer
import dev.sluide.textediting.CommentSyntax
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Label
import javafx.scene.control.Tooltip
import javafx.scene.layout.HBox
import javafx.scene.layout.Pane
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import javafx.util.Subscription
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The dots beside the lines of a `.gitignore` ([GitignoreDots]) in a real view of [IgnoreFileViewer]. Needs a display:
 * the gutter's rows exist only in a shown view.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class GitignoreFileViewUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()
    private val effects = IgnoreRuleEffects()
    private var lookups = 0

    /** Answers of lookups wait here, to be given later, when [deferred]. */
    private var deferred = false
    private val pending = mutableListOf<(IgnoreFileEffects?) -> Unit>()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 500.0, 300.0)
        stage.show()
    }

    // Lines: 0 comment, 1 build/ (active), 2 blank, 3 *.log (tracked only), 4 old (no effect).
    private val answer =
        IgnoreFileEffects(
            mapOf(
                1 to IgnoreLineEffect(1, 0, 0, listOf("build/"), emptyList()),
                3 to IgnoreLineEffect(0, 0, 2, emptyList(), listOf("a.txt", "b.txt")),
            ),
            complete = true,
        )

    /** The host of a window with the [service] if not `null`, without code editor extensions. */
    private fun host(service: IgnoreRuleEffects?) =
        object : FileViewHost {
            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override fun <T : Any> windowService(type: Class<T>): T? =
                if (type == IgnoreRuleEffects::class.java) type.cast(service) else null
        }

    private fun open(
        name: String,
        robot: FxRobot,
        service: IgnoreRuleEffects? = effects,
    ): FileView {
        service?.lookup = { _, done ->
            lookups++
            if (deferred) pending += done else done(answer)
        }
        val file = dir.resolve(name).apply { writeText("# c\nbuild/\n\n*.log\nold\n") }
        val view = WaitForAsyncUtils.asyncFx<FileView> { IgnoreFileViewer().open(file) }.get()
        robot.interact {
            container.children.setAll(view.node)
            view.host = host(service)
        }
        WaitForAsyncUtils.waitForFxEvents()
        return view
    }

    /** The dot nodes by the line number (1-based) of their row. */
    private fun dotNodes(robot: FxRobot): Map<String, Node> {
        WaitForAsyncUtils.waitForFxEvents()
        return robot
            .lookup(".$GUTTER_STYLE")
            .queryAllAs(HBox::class.java)
            .mapNotNull { row ->
                val dot =
                    row.children
                        .filterIsInstance<Pane>()
                        .flatMap { it.children }
                        .firstOrNull { "ignore-rule-mark" in it.styleClass } ?: return@mapNotNull null
                (row.children.first() as Label).text.trim() to dot
            }.toMap()
    }

    private fun kinds(robot: FxRobot) =
        dotNodes(robot).mapValues { (_, dot) -> dot.styleClass.single { it != "ignore-rule-mark" } }

    @Test
    fun `dots show the effect of each pattern line, none for comments and blanks`(robot: FxRobot) {
        val view = open(".gitignore", robot).codeView()
        assertEquals(
            mapOf("2" to "ignore-rule-active", "4" to "ignore-rule-tracked", "5" to "ignore-rule-none"),
            kinds(robot),
        )
        val dot = dotNodes(robot).getValue("2")
        assertEquals(7.0 to 7.0, dot.layoutBounds.width to dot.layoutBounds.height, "a 7 px circle")
        val tooltip = dot.properties["javafx.scene.control.Tooltip"] as Tooltip
        assertEquals("Ignores 1 path: build/", tooltip.text)

        val row = robot.lookup(".code-editor-toolbar").queryAs(WrappingToolbar::class.java)
        assertTrue(row.isVisible, "a toolbar of its own")
        assertSame(view.softWrapButton, row.leading.first().lookup(".soft-wrap-toggle"), "Soft Wrap in the first group")
    }

    @Test
    fun `without the service there are no dots`(robot: FxRobot) {
        open(".gitignore", robot, service = null)
        assertTrue(dotNodes(robot).isEmpty())
    }

    @Test
    fun `other ignore files stay plain code views`(robot: FxRobot) {
        val view = open(".dockerignore", robot)
        assertTrue(view.isCodeView())
        assertTrue(dotNodes(robot).isEmpty())
    }

    @Test
    fun `an edited line loses its dot`(robot: FxRobot) {
        val view = open(".gitignore", robot).codeView()
        robot.interact { view.area.insertText(view.area.getAbsolutePosition(1, 5), "s") }
        assertEquals(mapOf("4" to "ignore-rule-tracked", "5" to "ignore-rule-none"), kinds(robot))
    }

    @Test
    fun `saving looks the effects up again`(robot: FxRobot) {
        val view = open(".gitignore", robot).codeView()
        val before = lookups
        robot.interact {
            view.area.appendText("more\n")
            view.save()
        }
        assertEquals(before + 1, lookups)
    }

    @Test
    fun `renamed away from gitignore the view keeps its text and loses its dots`(robot: FxRobot) {
        val view = open(".gitignore", robot).codeView()
        robot.interact { view.area.appendText("more\n") }
        var moved = false
        robot.interact { moved = view.moved(dir.resolve("notes.txt")) }
        assertTrue(moved)
        assertTrue(dotNodes(robot).isEmpty())
        assertTrue(view.text.endsWith("more\n"))
    }

    @Test
    fun `replacing all of many matches shifts the dots once`(robot: FxRobot) {
        val file = dir.resolve(".gitignore").apply { writeText((1..50).joinToString("") { "build$it/\n" }) }
        var told = 0
        // The gitignore viewer, with the dots told of the text through a counting wrapper of the editor.
        val viewer =
            object : CodeFileViewer(setOf("gitignore"), CoreHighlighters.ignoreFile, CommentSyntax.HASH) {
                override fun extend(editor: ExtensibleCodeEditor): AutoCloseable {
                    // Counts how often the dots are told of a change of the text.
                    val counting =
                        object : ExtensibleCodeEditor by editor {
                            override fun onTextChanged(action: () -> Unit): Subscription =
                                editor.onTextChanged {
                                    told++
                                    action()
                                }
                        }
                    return GitignoreDots(counting)
                }
            }
        val view = WaitForAsyncUtils.asyncFx<CodeViewDriver> { viewer.open(file).codeView() }.get()
        robot.interact { container.children.setAll(view.node) }

        robot.interact {
            view.findBar.open(replacing = true)
            view.findBar.query.text = "build"
            view.findBar.replacement.text = "out"
            view.findBar.replaceAll()
        }

        assertTrue(view.text.startsWith("out1/\n"))
        assertEquals(1, told)
    }

    @Test
    fun `disposed, the view asks no new host for the effects`(robot: FxRobot) {
        val view = open(".gitignore", robot)
        robot.interact { view.dispose() }
        var asked = 0
        val later =
            object : FileViewHost {
                override fun openFile(file: Path) = false

                override fun openWebPage(uri: URI) {}

                override fun <T : Any> windowService(type: Class<T>): T? {
                    if (type == IgnoreRuleEffects::class.java) asked++
                    return null
                }
            }

        robot.interact { view.host = later }

        assertEquals(0, asked)
    }

    @Test
    fun `an answer after dispose is dropped`(robot: FxRobot) {
        deferred = true
        val view = open(".gitignore", robot)
        robot.interact { view.dispose() }
        robot.interact { pending.single()(answer) }
        assertTrue(dotNodes(robot).isEmpty())
    }
}
