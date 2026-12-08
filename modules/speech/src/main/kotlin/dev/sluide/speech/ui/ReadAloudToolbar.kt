package dev.sluide.speech.ui

import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.media.PlaybackSpeeds
import dev.sluide.speech.engine.Gender
import javafx.scene.control.Button
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.control.ListCell
import javafx.scene.control.MenuButton
import javafx.scene.control.RadioMenuItem
import javafx.scene.control.ToggleGroup
import javafx.scene.control.Tooltip
import javafx.scene.layout.Region
import javafx.scene.text.Text
import org.kordamp.ikonli.javafx.FontIcon
import org.kordamp.ikonli.materialdesign2.MaterialDesignP
import org.kordamp.ikonli.materialdesign2.MaterialDesignS
import kotlin.math.abs
import kotlin.math.ceil

/**
 * The toolbar of the Read Aloud tab: Play/Pause and Stop, the accent and gender pickers, the speed menu, and the status
 * text at the right; the controls are a [ToolbarGroup] ([ToolbarGroup.Rank.READ_ALOUD], ADR 0207) whose compact form
 * is Play, Stop and one [VoiceMenu]. With [embedded] (inside another toolbar) [node] is that group, with the status as
 * its last node, and has no bar background or padding of its own. It forwards the user's choices to [model] and shows
 * what [show] is given.
 */
internal class ReadAloudToolbar(
    private val model: ReadAloudModel,
    private val play: () -> Unit,
    embedded: Boolean = false,
) {
    private val playButton = newPlayButton("speech-play")
    private val stop = newStopButton("speech-stop")
    private val compactPlay = newPlayButton("speech-play-compact")
    private val compactStop = newStopButton("speech-stop-compact")
    private val accent =
        ComboBox<String>().apply {
            id = "speech-accent"
            isFocusTraversable = false
            tooltip = Tooltip("Accent")
            setCellFactory { NamedCell(VoiceChoice::accentName) }
            buttonCell = NamedCell(VoiceChoice::accentName)
            items.setAll(VoiceChoice.accents(model.voices))
        }
    private val gender =
        ComboBox<Gender>().apply {
            id = "speech-gender"
            isFocusTraversable = false
            tooltip = Tooltip("Voice gender")
            setCellFactory { NamedCell(VoiceChoice::genderName) }
            buttonCell = NamedCell(VoiceChoice::genderName)
        }
    private val speed =
        MenuButton().apply {
            id = "speech-speed"
            isFocusTraversable = false
            tooltip = Tooltip("Speed")
        }
    private val speedItems =
        ToggleGroup().let { group ->
            PlaybackSpeeds.ALL.map { rate ->
                RadioMenuItem(PlaybackSpeeds.label(rate)).apply {
                    toggleGroup = group
                    setOnAction { model.setSpeed(rate) }
                }
            }
        }
    private val status = newStatus("speech-status")
    private val compactStatus = newStatus("speech-status-compact")
    private val voiceMenu =
        VoiceMenu(model.voices, ::chooseAccent, ::chooseGender, { model.setSpeed(it) })
    private var mode = PlayMode.PLAY
    private var shownMode: PlayMode? = null
    private var updating = false

    /**
     * The group of the controls. The compact form has its own Play and Stop buttons and, embedded, its own status
     * label: a node has one parent, and the buttons share their actions and [show] sets both pairs alike. Not embedded
     * (the tab), the status is a plain node at the right of the [WrappingToolbar], shared by both forms.
     */
    private val group =
        ToolbarGroup(
            listOf(playButton, stop, accent, gender, speed) + if (embedded) listOf(status) else emptyList(),
            listOf(compactPlay, compactStop, voiceMenu.node) + if (embedded) listOf(compactStatus) else emptyList(),
            ToolbarGroup.Rank.READ_ALOUD,
        ).apply { styleClass += "speech-controls" }

    val node: Region =
        if (embedded) {
            group
        } else {
            WrappingToolbar().apply {
                leading.setAll(group)
                trailing.setAll(status)
                styleClass += "speech-controls"
                styleClass += "speech-toolbar"
            }
        }

    init {
        speed.items.addAll(speedItems)
        accent.valueProperty().subscribe { _, language ->
            if (!updating && language != null) chooseAccent(language)
        }
        gender.valueProperty().subscribe { _, chosen ->
            if (!updating && chosen != null) chooseGender(chosen)
        }
        for (button in listOf(playButton, compactPlay)) {
            button.setOnAction { if (mode == PlayMode.PLAY) play() else model.togglePause() }
        }
        show(model.ui)
    }

    private fun chooseAccent(language: String) {
        val voice = VoiceChoice.voiceFor(model.voices, language, model.ui.voice?.gender ?: Gender.FEMALE)
        if (voice != null) model.setVoice(voice)
        show(model.ui)
    }

    private fun chooseGender(chosen: Gender) {
        val language = accent.value ?: model.ui.voice?.language
        val voice = language?.let { VoiceChoice.voiceFor(model.voices, it, chosen) }
        if (voice != null) model.setVoice(voice)
        show(model.ui)
    }

    fun show(ui: ReadAloudUi) {
        mode = ui.playMode
        if (shownMode != ui.playMode) {
            shownMode = ui.playMode
            val (icon, tip) =
                when (ui.playMode) {
                    PlayMode.PLAY -> MaterialDesignP.PLAY to "Play (Shortcut+Enter)"
                    PlayMode.PAUSE -> MaterialDesignP.PAUSE to "Pause (Space)"
                    PlayMode.RESUME -> MaterialDesignP.PLAY to "Resume (Space)"
                }
            for (button in listOf(playButton, compactPlay)) {
                button.graphic = FontIcon(icon)
                button.tooltip = Tooltip(tip)
            }
        }
        for (button in listOf(playButton, compactPlay)) button.isDisable = !ui.playEnabled
        for (button in listOf(stop, compactStop)) button.isDisable = !ui.stopEnabled
        status.text = ui.status
        compactStatus.text = ui.status
        speed.text = PlaybackSpeeds.label(ui.speed)
        PlaybackSpeeds.ALL.forEachIndexed { i, rate -> speedItems[i].isSelected = abs(rate - ui.speed) < 1e-9 }
        voiceMenu.show(model.voices, ui.voice, ui.speed)
        updating = true
        try {
            val shown = ui.voice
            accent.value = shown?.language
            // Replaced only when they differ: show() runs at least once per sentence, and an open list would reset.
            val genders = shown?.let { VoiceChoice.genders(model.voices, it.language) }.orEmpty()
            if (gender.items != genders) gender.items.setAll(genders)
            gender.value = shown?.gender
        } finally {
            updating = false
        }
    }

    private fun newPlayButton(buttonId: String) =
        Button().apply {
            id = buttonId
            isFocusTraversable = false
        }

    private fun newStopButton(buttonId: String) =
        Button(null, FontIcon(MaterialDesignS.STOP)).apply {
            id = buttonId
            isFocusTraversable = false
            tooltip = Tooltip("Stop (Escape)")
            setOnAction { model.stop() }
        }

    /**
     * The status text. A group's width must not depend on changing text (ADR 0207), or pressing Play could compact the
     * toolbar: it has one width, that of the longest counter in its font, cuts a longer text with an ellipsis and
     * shows the whole text in a tooltip.
     */
    private fun newStatus(labelId: String) =
        Label().apply {
            id = labelId
            styleClass += "speech-status"
            minWidth = 0.0

            fun fixWidth() {
                val widest = Text(WIDEST_STATUS).also { it.font = font }
                prefWidth = ceil(widest.layoutBounds.width + insets.left + insets.right)
            }
            // The font does not change with the padding alone (a pseudo-class keeps the style helper), so follow both.
            fontProperty().subscribe { _ -> fixWidth() }
            insetsProperty().subscribe { _ -> fixWidth() }
            val full = Tooltip().also { it.textProperty().bind(textProperty()) }
            textProperty().subscribe { text ->
                val wanted = if (text.isNullOrEmpty()) null else full
                if (tooltip !== wanted) tooltip = wanted
            }
        }

    private class NamedCell<T>(
        private val name: (T) -> String,
    ) : ListCell<T>() {
        override fun updateItem(
            item: T?,
            empty: Boolean,
        ) {
            super.updateItem(item, empty)
            text = if (empty || item == null) null else name(item)
        }
    }

    private companion object {
        const val WIDEST_STATUS = "Sentence 999 of 999"
    }
}
