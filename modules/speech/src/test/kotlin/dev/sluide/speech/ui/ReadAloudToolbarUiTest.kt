package dev.sluide.speech.ui

import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.media.PlaybackSpeeds
import dev.sluide.speech.engine.Gender
import dev.sluide.speech.engine.Voice
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.control.MenuButton
import javafx.scene.control.RadioMenuItem
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.util.concurrent.Callable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The Read Aloud toolbar's group in a [WrappingToolbar]: its compact form, the two forms' shared state, the fixed
 * width of the status and the 24 px height under the module's stylesheet. Needs a scene, as these are layout and CSS.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class ReadAloudToolbarUiTest {
    private var host = FakeHost().also { it.onFx = javafx.application.Platform::runLater }
    private lateinit var toolbar: ReadAloudToolbar
    private val row = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(row, 700.0, 100.0)
        stage.show()
    }

    private var plays = 0

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get()

    @Test
    fun `a changing status neither widens the group nor makes it compact`() {
        val bar = shown(700.0)
        val group = toolbar.node as ToolbarGroup
        val full = fx { Math.ceil(group.prefWidth(-1.0)) }
        fx {
            bar.maxWidth = full // just wide enough for the full form with an empty status
            row.requestLayout()
            row.layout()
            assertFalse(group.compactProperty.get())
        }
        val prefWidth = fx { bar.prefWidth(-1.0) }
        val statuses =
            listOf(
                "Sentence 12 of 140",
                "No audio output: No line matching interface SourceDataLine supporting format PCM_FLOAT",
            )
        for (status in statuses) {
            fx {
                toolbar.show(model.ui.copy(status = status))
                row.requestLayout()
                row.layout()
                assertFalse(group.compactProperty.get(), "compact with the status '$status'")
                assertEquals(prefWidth, bar.prefWidth(-1.0), "the toolbar's width with the status '$status'")
            }
        }
    }

    @Test
    fun `the status shows its full text in a tooltip, and none while empty`() {
        shown(700.0)
        val status = find("speech-status") as Label
        assertEquals(null, fx { status.tooltip })
        fx { toolbar.show(model.ui.copy(status = "Sentence 12 of 140")) }
        assertEquals("Sentence 12 of 140", fx { status.tooltip.text })
        fx { toolbar.show(model.ui.copy(status = "")) }
        assertEquals(null, fx { status.tooltip })
    }

    @Test
    fun `the status keeps one tooltip while its text changes`() {
        shown(700.0)
        val status = find("speech-status") as Label
        fx { toolbar.show(model.ui.copy(status = "Sentence 1 of 140")) }
        val tooltip = fx { status.tooltip }
        fx { toolbar.show(model.ui.copy(status = "Sentence 2 of 140")) }
        assertSame(tooltip, fx { status.tooltip })
        assertEquals("Sentence 2 of 140", fx { status.tooltip.text })
    }

    @Test
    fun `the status width follows the font, so the widest counter is shown whole`() {
        shown(700.0)
        val counter = "Sentence 999 of 999"
        fx {
            row.style = "-fx-font-size: 18px"
            toolbar.show(model.ui.copy(status = counter))
            row.applyCss()
            row.layout()
        }
        fx {
            val status = find("speech-status") as Label
            val shown = status.lookup(".text") as javafx.scene.text.Text
            assertEquals(counter, shown.text, "the label is ${status.width} wide")
        }
    }

    @Test
    fun `the tab toolbar leads with the read aloud group and ends with the status`() {
        val tab = fx { ReadAloudToolbar(ReadAloudModel(host), {}, embedded = false) }
        val bar = fx { tab.node as WrappingToolbar }
        assertEquals(1, fx { bar.leading.size })
        val group = fx { bar.leading[0] }
        assertIs<ToolbarGroup>(group)
        assertEquals(ToolbarGroup.Rank.READ_ALOUD, group.compactRank)
        assertEquals(listOf("speech-status"), fx { bar.trailing.map { it.id } })
        // the status is the toolbar's own node at the right, not a second one in the group
        assertEquals(null, fx { group.lookup("#speech-status") })
        assertEquals(null, fx { group.lookup("#speech-status-compact") })
    }

    @Test
    fun `the embedded group carries the speech font class and ends with the status in both forms`() {
        shown(700.0)
        val group = fx { toolbar.node as ToolbarGroup }
        assertTrue(fx { "speech-controls" in group.styleClass })
        for (id in listOf("speech-status", "speech-status-compact")) {
            assertTrue(fx { find(id).parent.childrenUnmodifiable.last() === find(id) }, "$id is last")
        }
    }

    @Test
    fun `the voice menu has headers and radio sections in order and is not focus-traversable`() {
        shown(700.0)
        val menu = find("speech-voice") as MenuButton
        fx {
            val speeds = PlaybackSpeeds.ALL.map(PlaybackSpeeds::label)
            val sections =
                listOf("Language", "American English", "British English", null, "Voice", "Female", null, "Speed")
            assertEquals(sections + speeds, menu.items.map { it.text })
            for (header in listOf("Language", "Voice", "Speed")) {
                assertTrue(menu.items.first { it.text == header }.isDisable, "$header is a header")
            }
            assertTrue(menu.items.filterIsInstance<RadioMenuItem>().none { it.isDisable })
            assertFalse(menu.isFocusTraversable)
            assertEquals("Voice", menu.tooltip.text)
            val radios = menu.items.filterIsInstance<RadioMenuItem>()
            val accents = radios.take(2)
            assertNotNull(accents[0].toggleGroup)
            assertSame(accents[0].toggleGroup, accents[1].toggleGroup)
            val rates = radios.filter { it.text in speeds }
            assertSame(rates.first().toggleGroup, rates.last().toggleGroup)
            assertTrue(rates.first().toggleGroup !== accents[0].toggleGroup)
        }
    }

    @Test
    fun `the gender items stay while the speed changes, and go with the voice`() {
        shown(700.0)
        val female = voiceItem("Female")
        fx { (find("speech-speed") as MenuButton).items[4].fire() }
        assertSame(female, voiceItem("Female"))
        fx { toolbar.show(model.ui.copy(voice = null)) }
        fx {
            val items = (find("speech-voice") as MenuButton).items.filterIsInstance<RadioMenuItem>()
            assertTrue(items.none { it.text == "Female" || it.text == "Male" })
            assertTrue(items.filter { it.text!!.endsWith("English") }.none { it.isSelected })
        }
    }

    @Test
    fun `the buttons of both forms stay out of the focus chain, and stop says its key`() {
        shown(700.0)
        fx {
            for (id in listOf("speech-play", "speech-stop", "speech-play-compact", "speech-stop-compact")) {
                assertFalse((find(id) as Button).isFocusTraversable, id)
            }
            for (id in listOf("speech-stop", "speech-stop-compact")) {
                assertEquals("Stop (Escape)", (find(id) as Button).tooltip.text, id)
            }
        }
    }

    @Test
    fun `play starts a reading in the play state and pauses it in the pause state, in both forms`() {
        shown(700.0)
        for (id in listOf("speech-play", "speech-play-compact")) {
            plays = 0
            fx { toolbar.show(model.ui.copy(playMode = PlayMode.PAUSE, playEnabled = true)) }
            fx { (find(id) as Button).fire() }
            assertEquals(0, plays, "$id pauses, it does not start")
            fx { toolbar.show(model.ui.copy(playMode = PlayMode.PLAY, playEnabled = true)) }
            fx { (find(id) as Button).fire() }
            assertEquals(1, plays, "$id starts")
        }
    }

    @Test
    fun `play pauses a running reading, from either form`() {
        shown(700.0)
        fx { model.playText("Hello there.", false, 0, null) }
        for ((index, id) in listOf("speech-play", "speech-play-compact").withIndex()) {
            fx { assertEquals(PlayMode.PAUSE, model.ui.playMode) }
            fx { (find(id) as Button).fire() }
            assertEquals(index + 1, host.reading.calls.count { it == "pause" }, "$id pauses the reading")
        }
    }

    @Test
    fun `both stop buttons follow whether stop is possible`() {
        shown(700.0)
        for (enabled in listOf(false, true, false)) {
            fx { toolbar.show(model.ui.copy(stopEnabled = enabled)) }
            fx {
                for (id in listOf("speech-stop", "speech-stop-compact")) {
                    assertEquals(!enabled, (find(id) as Button).isDisabled, "$id with stopEnabled=$enabled")
                }
            }
        }
    }

    @Test
    fun `showing the model's own voice does not choose another voice of the same accent and gender`() {
        val sky = Voice("af_sky", "Sky", "en-US", Gender.FEMALE, "B-", "fake")
        host = FakeHost(listOf(HEART, sky, EMMA, GEORGE), preferredVoiceId = sky.id)
        host.onFx = javafx.application.Platform::runLater
        shown(700.0)
        fx { assertEquals(sky, model.ui.voice) }
        assertEquals(emptyList(), host.saved)
    }

    @Test
    fun `choosing an accent keeps the gender when the accent has it`() {
        val adam = Voice("am_adam", "Adam", "en-US", Gender.MALE, "C", "fake")
        host = FakeHost(listOf(HEART, adam, EMMA, GEORGE), preferredVoiceId = GEORGE.id)
        host.onFx = javafx.application.Platform::runLater
        shown(700.0)
        fx { voiceItem("American English").fire() }
        fx { assertEquals(adam, model.ui.voice) }
    }

    @Test
    fun `the pickers show a choice made in the menu without the owner's update`() {
        shown(700.0, wired = false)
        fx { voiceItem("British English").fire() }
        fx { assertEquals("en-GB", (find("speech-accent") as ComboBox<*>).value) }
        fx { voiceItem("Male").fire() }
        fx { assertEquals(Gender.MALE, (find("speech-gender") as ComboBox<*>).value) }
    }

    @Test
    fun `the status width follows a later change of its padding`() {
        shown(700.0)
        fx {
            val status = find("speech-status") as Label
            // a pseudo-class change restyles the label with its style helper kept: only the padding changes
            val rule = ".speech-status:wide { -fx-padding: 0 30 0 30; }"
            row.stylesheets +=
                "data:text/css;base64," +
                java.util.Base64
                    .getEncoder()
                    .encodeToString(rule.toByteArray())
            row.applyCss()
            status.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("wide"), true)
            row.applyCss()
            val widest =
                javafx.scene.text
                    .Text("Sentence 999 of 999")
                    .apply { font = status.font }
                    .layoutBounds.width
            assertEquals(30.0, status.insets.left)
            assertEquals(Math.ceil(widest + 60 + 1), status.prefWidth(-1.0))
        }
    }

    @Test
    fun `only the shown gender is selected in the voice menu`() {
        shown(700.0)
        fx { voiceItem("British English").fire() }
        fx {
            assertTrue(voiceItem("Female").isSelected)
            assertFalse(voiceItem("Male").isSelected)
        }
    }

    @Test
    fun `the status label has no minimum width and a width that covers its widest counter with its padding`() {
        shown(700.0)
        fx {
            val status = find("speech-status") as Label
            assertEquals(0.0, status.minWidth)
            assertTrue("speech-status" in status.styleClass)
            val widest =
                javafx.scene.text
                    .Text("Sentence 999 of 999")
                    .apply { font = status.font }
                    .layoutBounds.width
            assertTrue(status.insets.left > 0, "the stylesheet's padding is applied")
            assertEquals(Math.ceil(widest + status.insets.left + status.insets.right + 1), status.prefWidth(-1.0))
        }
    }

    @Test
    fun `the voice menu keeps only the shown gender items in its group`() {
        shown(700.0)

        fun pick(language: String) =
            fx {
                @Suppress("UNCHECKED_CAST")
                (find("speech-accent") as ComboBox<String>).value = language
            }
        for (language in listOf("en-GB", "en-US", "en-GB", "en-US")) pick(language)
        fx {
            val shownGenders =
                (find("speech-voice") as MenuButton)
                    .items
                    .filterIsInstance<RadioMenuItem>()
                    .filter { it.text == "Female" || it.text == "Male" }
            assertEquals(listOf("Female"), shownGenders.map { it.text })
            assertEquals<List<Any?>>(
                shownGenders,
                shownGenders
                    .single()
                    .toggleGroup.toggles
                    .toList(),
            )
        }
    }

    /** A toolbar in a [WrappingToolbar] [width] wide: a narrow one shows the compact form. */
    private fun shown(
        width: Double,
        wired: Boolean = true,
    ): WrappingToolbar =
        fx {
            val model = ReadAloudModel(host)
            toolbar = ReadAloudToolbar(model, { plays++ }, embedded = true)
            if (wired) model.onChange = { toolbar.show(model.ui) }
            this.model = model
            val bar =
                WrappingToolbar().apply {
                    leading.setAll(toolbar.node)
                    maxWidth = width
                }
            row.stylesheets.setAll(SPEECH_CSS)
            row.children.setAll(bar)
            row.applyCss()
            row.layout()
            bar
        }

    private lateinit var model: ReadAloudModel

    private fun find(id: String): Node = fx { assertNotNull(toolbar.node.lookup("#$id"), "no #$id") }

    private fun voiceItem(text: String): RadioMenuItem =
        fx { (find("speech-voice") as MenuButton).items.filterIsInstance<RadioMenuItem>().first { it.text == text } }

    @Test
    fun `the embedded toolbar is a read aloud group`() {
        shown(700.0)
        val group = fx { toolbar.node }
        assertTrue(group is ToolbarGroup, "is a ${group::class}")
        assertEquals(ToolbarGroup.Rank.READ_ALOUD, group.compactRank)
    }

    @Test
    fun `a choice in the voice menu reaches the model and the pickers`() {
        shown(700.0)
        fx { voiceItem("British English").fire() }
        fx {
            assertEquals("en-GB", model.ui.voice?.language)
            assertEquals("en-GB", (find("speech-accent") as ComboBox<*>).value)
        }
        fx { voiceItem("Male").fire() }
        fx {
            assertEquals(GEORGE, model.ui.voice)
            assertEquals("Male", (find("speech-gender") as ComboBox<*>).buttonCell.text)
        }
        fx { voiceItem("1.5×").fire() }
        fx {
            assertEquals(1.5, model.ui.speed)
            assertEquals("1.5×", (find("speech-speed") as MenuButton).text)
        }
    }

    @Test
    fun `a choice in the pickers selects the voice menu items`() {
        shown(700.0)
        fx {
            @Suppress("UNCHECKED_CAST")
            (find("speech-accent") as ComboBox<String>).value = "en-GB"
            assertEquals(EMMA, model.ui.voice)
            @Suppress("UNCHECKED_CAST")
            (find("speech-gender") as ComboBox<dev.sluide.speech.engine.Gender>).value =
                dev.sluide.speech.engine.Gender.MALE
            (find("speech-speed") as MenuButton).items[4].fire()
        }
        fx {
            assertTrue(voiceItem("British English").isSelected)
            assertFalse(voiceItem("American English").isSelected)
            assertTrue(voiceItem("Male").isSelected)
            assertFalse(voiceItem("Female").isSelected)
            assertTrue(voiceItem("1.5×").isSelected)
        }
    }

    @Test
    fun `in a narrow toolbar the compact form shows play, stop and the voice menu`() {
        shown(300.0)
        fx {
            val group = toolbar.node as ToolbarGroup
            assertTrue(group.compactProperty.get())
            val compact = listOf("speech-play-compact", "speech-stop-compact", "speech-voice").map { find(it) }
            assertTrue(compact.all { it.parent.isVisible && (it as javafx.scene.layout.Region).width > 0 })
            assertFalse(find("speech-accent").parent.isVisible)
            assertFalse(find("speech-gender").parent.isVisible)
        }
    }

    @Test
    fun `the compact play and stop act and show like the full ones`() {
        shown(300.0)
        fx { toolbar.show(model.ui.copy(playEnabled = true)) }
        fx { (find("speech-play-compact") as Button).fire() }
        assertEquals(1, plays)
        fx { toolbar.show(model.ui.copy(playMode = PlayMode.PAUSE, playEnabled = false, stopEnabled = true)) }
        fx {
            val full = find("speech-play") as Button
            val compact = find("speech-play-compact") as Button
            assertEquals(full.tooltip.text, compact.tooltip.text)
            assertEquals("Pause (Space)", compact.tooltip.text)
            assertTrue(compact.isDisabled)
            assertFalse((find("speech-stop-compact") as Button).isDisabled)
            assertEquals(
                (full.graphic as org.kordamp.ikonli.javafx.FontIcon).iconLiteral,
                (compact.graphic as org.kordamp.ikonli.javafx.FontIcon).iconLiteral,
            )
        }
    }

    @Test
    fun `the compact stop reaches the model`() {
        shown(300.0)
        fx { model.playText("Hello there.", false, 0, null) }
        fx { assertFalse((find("speech-stop-compact") as Button).isDisabled) }
        fx { (find("speech-stop-compact") as Button).fire() }
        fx { assertFalse(model.reading) }
    }

    @Test
    fun `the compact status shows the status`() {
        shown(300.0)
        fx { toolbar.show(model.ui.copy(status = "Reading")) }
        fx { assertEquals("Reading", (find("speech-status-compact") as Label).text) }
    }

    @Test
    fun `every control of both forms is 24 px high`() {
        val bar = shown(700.0)
        fx {
            for (id in listOf("speech-play", "speech-stop", "speech-accent", "speech-gender", "speech-speed")) {
                assertEquals(24.0, (find(id) as javafx.scene.layout.Region).height, id)
            }
        }
        fx {
            bar.maxWidth = 300.0
            row.requestLayout()
            row.layout()
            assertTrue((toolbar.node as ToolbarGroup).compactProperty.get())
            for (id in listOf("speech-play-compact", "speech-stop-compact", "speech-voice")) {
                assertEquals(24.0, (find(id) as javafx.scene.layout.Region).height, id)
            }
        }
    }

    private companion object {
        val SPEECH_CSS: String =
            ReadAloudToolbarUiTest::class.java.getResource("/dev/sluide/speech/speech.css")!!.toExternalForm()
    }
}
