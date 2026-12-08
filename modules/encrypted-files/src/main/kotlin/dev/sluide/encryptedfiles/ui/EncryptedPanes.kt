package dev.sluide.encryptedfiles.ui

import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.encryptedfiles.SluencFailure
import javafx.geometry.Pos
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.PasswordField
import javafx.scene.control.Tooltip
import javafx.scene.layout.HBox
import javafx.scene.layout.VBox
import javafx.scene.text.Text
import org.kordamp.ikonli.javafx.FontIcon
import org.kordamp.ikonli.materialdesign2.MaterialDesignK
import org.kordamp.ikonli.materialdesign2.MaterialDesignL
import kotlin.math.ceil

/**
 * What a locked tab shows: a centred column with a large lock, "`<name>` is encrypted.", the password field, Unlock
 * (the default button, so Enter unlocks) and a message line for "Unlocking…" or why the last unlock failed. Without a
 * viewer for the inner type it shows only why, with neither field nor button.
 */
internal class LockedPane(
    onUnlock: () -> Unit,
) {
    private val title = Label().apply { styleClass += "encrypted-title" }

    val field =
        PasswordField().apply {
            promptText = "Password"
            styleClass += "encrypted-password"
            // Enter in the field unlocks once, and the default button does not see the key again.
            setOnAction { event ->
                event.consume()
                onUnlock()
            }
        }

    val unlockButton =
        Button("Unlock").apply {
            isDefaultButton = true
            setOnAction { onUnlock() }
        }

    val message = Label().apply { styleClass += "encrypted-message" }

    val node =
        VBox(
            FontIcon(MaterialDesignL.LOCK_OUTLINE).apply { styleClass += "encrypted-lock-icon" },
            title,
            field,
            unlockButton,
            message,
        ).apply {
            styleClass += "encrypted-locked"
            alignment = Pos.CENTER
            isFillWidth = false
        }

    /** Shows the pane for [name]: [busy] while unlocking, with [text] below (or none), the field only if [canUnlock]. */
    fun show(
        name: String,
        canUnlock: Boolean,
        busy: Boolean,
        text: String?,
    ) {
        title.text = encryptedTitle(name)
        for (control in listOf(field, unlockButton)) {
            control.isVisible = canUnlock
            control.isManaged = canUnlock
            control.isDisable = busy
        }
        message.text = text.orEmpty()
        message.isVisible = !text.isNullOrEmpty()
        message.isManaged = message.isVisible
    }
}

/**
 * The strip above an unlocked tab's view: the open lock, "Encrypted · unlocked", a message (a warning or why a save
 * failed), Change Password… and Lock at the right.
 */
internal class UnlockedStrip(
    onLock: () -> Unit,
    onChangePassword: () -> Unit,
) {
    /**
     * A group's width must not depend on changing text (ADR 0207): the message has the width of the widest regular
     * warning, cuts a longer text short with an ellipsis and shows the whole text in a tooltip.
     */
    val message =
        Label().apply {
            styleClass += "encrypted-strip-message"
            minWidth = 0.0

            fun fixWidth() {
                val widest = Text(WIDEST_MESSAGE).also { it.font = font }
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

    val lockButton =
        Button("Lock", FontIcon(MaterialDesignL.LOCK_OUTLINE)).apply {
            styleClass += "encrypted-strip-button"
            tooltip = Tooltip(LOCK_TOOLTIP)
            isFocusTraversable = false
            setOnAction { onLock() }
        }

    val changePasswordButton =
        Button(CHANGE_PASSWORD_TEXT, FontIcon(MaterialDesignK.KEY_CHANGE)).apply {
            styleClass += "encrypted-strip-button"
            isFocusTraversable = false
            setOnAction { onChangePassword() }
        }

    val node =
        WrappingToolbar().apply {
            styleClass += "encrypted-strip"
            // One group per feature (ADR 0207): the state, the message (no room while empty), the commands.
            val state =
                HBox(
                    FontIcon(MaterialDesignL.LOCK_OPEN_VARIANT_OUTLINE).apply { styleClass += "encrypted-strip-icon" },
                    Label(UNLOCKED_TEXT),
                ).apply {
                    styleClass += "encrypted-strip-state"
                    alignment = Pos.CENTER_LEFT
                }
            leading.setAll(ToolbarGroup(listOf(state)), ToolbarGroup(listOf(message)))
            trailing.setAll(ToolbarGroup(listOf(changePasswordButton, lockButton)))
        }

    /** Shows [text] beside the state, or nothing. */
    fun show(text: String?) {
        message.text = text.orEmpty()
        message.isVisible = !text.isNullOrEmpty()
        message.isManaged = message.isVisible
    }
}

/** The widest regular text of the strip's message; it sets the label's width. */
private val WIDEST_MESSAGE = changedOnDiskWarning(SluencFailure.KEY_MISMATCH)
