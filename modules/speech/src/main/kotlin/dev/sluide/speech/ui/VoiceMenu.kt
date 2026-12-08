package dev.sluide.speech.ui

import dev.sluide.media.PlaybackSpeeds
import dev.sluide.speech.engine.Gender
import dev.sluide.speech.engine.Voice
import javafx.scene.control.MenuButton
import javafx.scene.control.MenuItem
import javafx.scene.control.RadioMenuItem
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.control.ToggleGroup
import javafx.scene.control.Tooltip
import org.kordamp.ikonli.javafx.FontIcon
import org.kordamp.ikonli.materialdesign2.MaterialDesignA
import kotlin.math.abs

/**
 * The compact form of the voice pickers (ADR 0207): one menu button with three radio sections, Language, Voice (the
 * genders of the chosen language) and Speed. It holds no state of its own: a choice goes to [onAccent], [onGender] or
 * [onSpeed], which are the calls of the full form's pickers, and [show] sets the selection from what the model shows.
 * No accelerators, not focus-traversable. FX thread.
 */
internal class VoiceMenu(
    voices: List<Voice>,
    private val onAccent: (String) -> Unit,
    private val onGender: (Gender) -> Unit,
    private val onSpeed: (Double) -> Unit,
) {
    private val accents = VoiceChoice.accents(voices)
    private val accentGroup = ToggleGroup()
    private val genderGroup = ToggleGroup()
    private val speedGroup = ToggleGroup()
    private val accentItems =
        accents.map { language ->
            radio(VoiceChoice.accentName(language), accentGroup) { onAccent(language) }
        }
    private val speedItems =
        PlaybackSpeeds.ALL.map { rate -> radio(PlaybackSpeeds.label(rate), speedGroup) { onSpeed(rate) } }
    private val genderHeader = header("Voice")
    private var shownGenders = emptyList<Gender>()

    val node: MenuButton =
        MenuButton(null, FontIcon(MaterialDesignA.ACCOUNT_VOICE)).apply {
            id = "speech-voice"
            isFocusTraversable = false
            tooltip = Tooltip("Voice")
            items.setAll(
                listOf(header("Language")) + accentItems + SeparatorMenuItem() + genderHeader +
                    SeparatorMenuItem() + header("Speed") + speedItems,
            )
        }

    /** Selects the language, gender and speed the model shows; replaces the gender items only when they differ. */
    fun show(
        voices: List<Voice>,
        voice: Voice?,
        speed: Double,
    ) {
        accentItems.forEachIndexed { i, item -> item.isSelected = accents[i] == voice?.language }
        val genders = voice?.let { VoiceChoice.genders(voices, it.language) }.orEmpty()
        if (genders != shownGenders) {
            shownGenders = genders
            val removed = node.items.filterIsInstance<GenderItem>()
            removed.forEach { it.toggleGroup = null }
            node.items.removeAll(removed)
            node.items.addAll(node.items.indexOf(genderHeader) + 1, genders.map { GenderItem(it) })
        }
        node.items.filterIsInstance<GenderItem>().forEach { it.isSelected = it.gender == voice?.gender }
        PlaybackSpeeds.ALL.forEachIndexed { i, rate -> speedItems[i].isSelected = abs(rate - speed) < 1e-9 }
    }

    private inner class GenderItem(
        val gender: Gender,
    ) : RadioMenuItem(VoiceChoice.genderName(gender)) {
        init {
            toggleGroup = genderGroup
            setOnAction { onGender(gender) }
        }
    }

    private fun radio(
        text: String,
        group: ToggleGroup,
        chosen: () -> Unit,
    ) = RadioMenuItem(text).apply {
        toggleGroup = group
        setOnAction { chosen() }
    }

    private fun header(text: String) = MenuItem(text).apply { isDisable = true }
}
