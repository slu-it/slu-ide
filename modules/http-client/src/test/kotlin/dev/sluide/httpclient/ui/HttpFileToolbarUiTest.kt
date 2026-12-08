package dev.sluide.httpclient.ui

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.TestHighlighters
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.core.groupContents
import dev.sluide.httpclient.HttpClientSession
import dev.sluide.httpclient.HttpFileViewer
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.Callable
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** The toolbar of the `.http` view: its feature groups and its message's width (ADR 0207). Needs a display. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class HttpFileToolbarUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()
    private val viewer = HttpFileViewer(TestHighlighters.registry)
    private val session = HttpClientSession(BackgroundTasks.forTests {})

    private val host =
        object : FileViewHost {
            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            private val services = WindowServices().apply { register(HttpClientSession::class.java, session) }

            override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
        }

    @AfterEach
    fun stop() = session.close()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 700.0, 400.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get()

    private fun open(robot: FxRobot): HttpFileView {
        val file = dir.resolve("api.http").apply { writeText("GET http://localhost/echo\n") }
        val view = fx { viewer.open(file) as HttpFileView }
        robot.interact {
            container.children.setAll(view.node)
            view.host = host
        }
        return view
    }

    @Test
    fun `the toolbar is a group each for Soft Wrap, Run and Cancel, the environment controls and the message`(
        robot: FxRobot,
    ) {
        val view = open(robot)
        val all =
            arrayOf(
                "soft-wrap-toggle",
                "http-run",
                "http-cancel",
                "http-environment",
                "http-auth",
                "http-clear-cookies",
                "http-message",
            )

        assertEquals(
            listOf(all.take(1), all.slice(1..2), all.slice(3..5), all.drop(6)),
            fx { view.toolbar.groupContents(*all) },
        )
    }

    @Test
    fun `a changing message keeps the toolbar's width and has one tooltip with the whole text`(robot: FxRobot) {
        val view = open(robot)
        val empty = fx { view.toolbar.prefWidth(-1.0) }

        robot.interact { view.clearCookies.fire() }
        val tooltip = fx { view.message.tooltip }
        assertEquals(empty, fx { view.toolbar.prefWidth(-1.0) }, "the toolbar's width with a short message")

        val long = "Could not do it: " + "because of a very long reason ".repeat(10)
        robot.interact { view.showMessage(long, error = true) }
        assertEquals(empty, fx { view.toolbar.prefWidth(-1.0) }, "the toolbar's width with a long message")
        assertEquals(0.0, fx { view.message.minWidth }, "a message may shrink with the row")
        assertSame(tooltip, fx { view.message.tooltip }, "one tooltip for the label")
        assertEquals(long, fx { view.message.tooltip.text }, "the tooltip has the whole text")
    }

    @Test
    fun `the message label is as wide as the widest regular message in its font, padding included`(robot: FxRobot) {
        val view = open(robot)

        val expected =
            fx {
                val widest =
                    javafx.scene.text
                        .Text("Token 'default' acquired (expires in 59 min)")
                        .also { it.font = view.message.font }
                Math.ceil(widest.layoutBounds.width + view.message.insets.left + view.message.insets.right + 1)
            }
        assertEquals(expected, fx { view.message.prefWidth })
    }
}
