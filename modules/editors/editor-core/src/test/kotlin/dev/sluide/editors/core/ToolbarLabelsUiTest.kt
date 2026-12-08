package dev.sluide.editors.core

import javafx.css.PseudoClass
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.Labeled
import javafx.scene.control.MenuButton
import javafx.scene.control.MenuItem
import javafx.scene.control.OverrunStyle
import javafx.scene.control.SplitMenuButton
import javafx.scene.control.Tooltip
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.Region
import javafx.scene.text.Text
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.kordamp.ikonli.javafx.FontIcon
import org.kordamp.ikonli.materialdesign2.MaterialDesignW
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.lang.ref.WeakReference
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * [fixedWidth] and [cutAtWidth] (ADR 0207) on shown controls: what they measure (the font, the insets, the graphic,
 * a menu button's skin) exists only once CSS has been applied, and whether a text is drawn whole only after layout.
 * The arithmetic is [ToolbarLabelsTest]'s.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class ToolbarLabelsUiTest {
    private val row = HBox()

    @TempDir
    lateinit var dir: Path

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(row, 800.0, 200.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(block).get()

    /** The kinds of control the functions are used on. */
    enum class Kind(
        val make: () -> Labeled,
    ) {
        LABEL({ Label() }),
        ICON({ Label(null, FontIcon(MaterialDesignW.WRAP)) }),
        BUTTON({ Button() }),
        MENU({ MenuButton() }),
        SPLIT({ SplitMenuButton() }),
    }

    /** The two functions. */
    enum class Width(
        val apply: Labeled.(String, String) -> Unit,
    ) {
        FIXED({ widest, more -> fixedWidth(widest, more) }),
        CUT({ widest, more -> cutAtWidth(widest, more) }),
    }

    /** Shows [control] alone in the row, with the probe sheet, and lays it out. */
    private fun <T : Labeled> show(control: T): T =
        fx {
            val sheet = dir.resolve("probe.css")
            sheet.writeText(SHEET)
            row.stylesheets.setAll(sheet.toUri().toString())
            control.styleClass += "probe"
            row.children.setAll(control)
            row.applyCss()
            row.layout()
            control
        }

    /** The control's width after CSS and layout with [text]. */
    private fun widthWith(
        control: Labeled,
        text: String,
    ): Double =
        fx {
            control.text = text
            row.applyCss()
            row.layout()
            control.width
        }

    /** Asserts that the control is as wide without text as with [widest], which it draws whole; returns that width. */
    private fun assertFixedAt(
        control: Labeled,
        widest: String,
    ): Double {
        val empty = widthWith(control, "")
        val full = widthWith(control, widest)
        assertEquals(empty, full, "the width without text and with '$widest'")
        assertEquals(widest, fx { control.drawnText() }, "the text drawn at that width")
        return full
    }

    @ParameterizedTest(name = "{0} {1} {2}")
    @CsvSource(
        "LABEL, FIXED, 88:88:88",
        "LABEL, CUT, Sentence 999 of 999",
        "ICON, FIXED, 88:88:88",
        "ICON, CUT, Sentence 999 of 999",
        "MENU, FIXED, Sentence 999 of 999",
        "MENU, CUT, Sentence 999 of 999",
        "SPLIT, CUT, Sentence 999 of 999",
        "BUTTON, CUT, JAVA_HOME",
        "MENU, CUT, JAVA_HOME",
    )
    fun `the widest value is drawn whole, at the width the control has without text`(
        kind: Kind,
        width: Width,
        widest: String,
    ) {
        // The widest among the more values: they count as well as the first.
        val control = show(fx { kind.make().apply { width.apply(this, "1", widest) } })

        assertFixedAt(control, widest)
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(names = ["MENU", "SPLIT"])
    fun `a menu button has its final width before its first layout, which draws the widest whole`(kind: Kind) {
        // One CSS pass and one layout pass, with no pulse between: the default arrow gets its padding from CSS after
        // the arrow button does, and a width that comes only with the arrow button's layout is too late for this pass.
        val drawn =
            fx {
                val control = kind.make().apply { fixedWidth("1600%") }
                row.children.setAll(control)
                control.text = "1600%"
                control.drawnText()
            }

        assertEquals("1600%", drawn)
    }

    @Test
    fun `cutAtWidth cuts a longer text with an ellipsis, also in a growing row, and lets the control shrink`() {
        // A caller's clip and unbounded width give way.
        val label =
            show(
                fx {
                    Label().apply {
                        textOverrun = OverrunStyle.CLIP
                        maxWidth = Double.MAX_VALUE
                        HBox.setHgrow(this, Priority.ALWAYS)
                        cutAtWidth("Sentence 9")
                    }
                },
            )
        val longer = "Sentence 999 of 999 and more"

        val drawn =
            fx {
                label.text = longer
                label.drawnText()
            }

        assertTrue(drawn != longer && drawn.endsWith(fx { label.ellipsisString }), drawn)
        assertEquals(fx { label.prefWidth }, fx { label.width }, "the width in a row that grows it")
        assertEquals(0.0, fx { label.minWidth })
    }

    @Test
    fun `fixedWidth gives minimum, preferred and maximum width one value, that of the widest text`() {
        val label = show(fx { Label().apply { fixedWidth("88:88:88") } })

        val (min, pref, max) = fx { listOf(label.minWidth, label.prefWidth, label.maxWidth) }

        assertTrue(pref >= fx { Text("88:88:88").also { it.font = label.font }.layoutBounds.width }, "$pref")
        assertEquals(listOf(pref, pref), listOf(min, max))
    }

    @Test
    fun `a bigger font widens the control, still drawing the widest whole`() {
        val label = show(fx { Label().apply { fixedWidth("88:88:88") } })
        val before = assertFixedAt(label, "88:88:88")

        fx { label.style = "-fx-font-size: 30px;" }

        val after = assertFixedAt(label, "88:88:88")
        assertTrue(after > before, "$before, then $after")
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource(
        "LABEL, wide, 24",
        "LABEL, right, 17",
        "ICON, gap, 11",
        "MENU, inner, 8",
        "MENU, arrow, 10",
    )
    fun `a pseudo-class that changes only padding or gap widens the control by exactly that`(
        kind: Kind,
        pseudoClass: String,
        added: Double,
    ) {
        val control = show(fx { kind.make().apply { cutAtWidth("Sentence 999 of 999") } })
        val before = assertFixedAt(control, "Sentence 999 of 999")

        fx { control.pseudoClassStateChanged(PseudoClass.getPseudoClass(pseudoClass), true) }

        assertEquals(before + added, assertFixedAt(control, "Sentence 999 of 999"))
    }

    @Test
    fun `replacing the graphic counts only the new one, removing it shrinks the control back`() {
        val label = show(fx { Label().apply { fixedWidth("88:88:88") } })
        val bare = assertFixedAt(label, "88:88:88")
        val old = Region().apply { prefWidth = 10.0 }
        val new = Region().apply { prefWidth = 40.0 }

        fx { label.graphic = old }
        val withOld = assertFixedAt(label, "88:88:88")
        fx { label.graphic = new }
        val withNew = assertFixedAt(label, "88:88:88")
        fx { old.prefWidth = 100.0 }
        val afterOldChanged = assertFixedAt(label, "88:88:88")
        fx { label.graphic = null }

        assertEquals(30.0, withNew - withOld)
        assertEquals(withNew, afterOldChanged, "the old graphic no longer counts")
        assertEquals(bare, assertFixedAt(label, "88:88:88"), "without the graphic")
    }

    @Test
    fun `a replaced graphic kept elsewhere does not keep the control`() {
        val old = Region()
        val control =
            fx {
                WeakReference(
                    Label().apply {
                        graphic = old
                        cutAtWidth("88")
                        graphic = Region()
                    },
                )
            }

        // Poll with a deadline: one System.gc() is only a request.
        val deadline = System.nanoTime() + 5_000_000_000
        while (control.get() != null && System.nanoTime() < deadline) {
            System.gc()
            Thread.sleep(10)
        }
        assertNull(control.get(), "the control, still subscribed to its old graphic's bounds")
        assertNotNull(old)
    }

    @Test
    fun `without the text tooltip, the caller's tooltip stays through every text`() {
        val own = Tooltip("JDK 25 in /opt/jdk")
        val label =
            show(
                fx {
                    Label().apply {
                        tooltip = own
                        cutAtWidth("88", textTooltip = false)
                    }
                },
            )

        val tooltips =
            fx {
                listOf("a", "", "b").map { text ->
                    label.text = text
                    label.tooltip
                }
            }

        assertEquals(listOf(own, own, own), tooltips)
    }

    @Test
    fun `the tooltip is one instance with the text while there is one, none without`() {
        val label = show(fx { Label().apply { cutAtWidth("88") } })

        val first =
            fx {
                label.text = "a"
                label.tooltip
            }
        val second =
            fx {
                label.text = "b"
                label.tooltip
            }
        val empty =
            fx {
                label.text = ""
                label.tooltip
            }
        val none =
            fx {
                label.text = null
                label.tooltip
            }
        val again =
            fx {
                label.text = "c"
                label.tooltip
            }

        assertNotNull(first)
        assertSame(first, second)
        assertSame(first, again)
        assertEquals("c", fx { again.text })
        assertNull(empty, "the tooltip for an empty text")
        assertNull(none, "the tooltip for no text")
    }

    @Test
    fun `a menu button's items keep their underscores, those there before and those added after`() {
        val before = MenuItem("JAVA_HOME")
        val after = MenuItem("GRADLE_HOME")
        val menu = show(fx { MenuButton(null, null, before).apply { cutAtWidth("JAVA_HOME") } })
        // Read before the next item comes: adding one would also reach the items there already.
        val beforeAtOnce = fx { before.isMnemonicParsing }

        fx { menu.items += after }

        assertEquals(
            listOf(false, false, false),
            fx {
                listOf(beforeAtOnce, before.isMnemonicParsing, after.isMnemonicParsing)
            },
        )
    }

    @Test
    fun `inside a toolbar, a changing text leaves the toolbar's width unchanged`() {
        val button = Button("Run")
        val status = Label()
        val other = Label("Other")
        val toolbar =
            fx {
                status.cutAtWidth("Sentence 999 of 999")
                WrappingToolbar().apply {
                    leading += ToolbarGroup(listOf(button, status))
                    trailing += other
                    row.children.setAll(this)
                }
            }

        val widths =
            fx { status.toolbar().widthsWith(status, listOf("", "1", "Sentence 999 of 999", "Sentence 999 of 999 ok")) }

        assertEquals(listOf(listOf(button, status), listOf(other)), fx { toolbar.groupNodes() })
        assertEquals(1, widths.toSet().size, "$widths")
    }

    private companion object {
        val SHEET =
            """
            .probe { -fx-padding: 0; -fx-graphic-text-gap: 4; }
            .probe:wide { -fx-padding: 0 12 0 12; }
            .probe:right { -fx-padding: 0 17 0 0; }
            .probe:gap { -fx-graphic-text-gap: 15; }
            .probe > .label { -fx-padding: 3 6 3 6; }
            .probe:inner > .label { -fx-padding: 3 10 3 10; }
            .probe > .arrow-button { -fx-padding: 4 4 4 0; }
            .probe:arrow > .arrow-button { -fx-padding: 4 14 4 0; }
            """.trimIndent()
    }
}
