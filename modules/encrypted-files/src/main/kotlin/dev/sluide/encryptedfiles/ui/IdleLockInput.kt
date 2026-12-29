package dev.sluide.encryptedfiles.ui

import dev.sluide.encryptedfiles.settings.EncryptedFilesSettings
import javafx.beans.value.ChangeListener
import javafx.event.Event
import javafx.event.EventHandler
import javafx.scene.Node
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseEvent
import javafx.scene.input.ScrollEvent
import javafx.util.Subscription

/**
 * What the input of an encrypted file's tab ([root]) means for its [idleLock]: while unlocked, a key press, mouse press
 * or scroll in the tab counts as activity, the idle time is followed as the setting changes and checked again when the
 * window gets the focus back, and the characters of a key that locked the tab are kept out of it. FX thread.
 */
internal class IdleLockInput(
    root: Node,
    private val idleLock: IdleLock,
    private val settings: EncryptedFilesSettings,
    private val isUnlocked: () -> Boolean,
) {
    /**
     * Whether a key press locked the tab (idle lock, Lock All): its typed character must not reach the field. Ends
     * when a key is released or the next key is pressed.
     */
    private var swallowTyped = false

    /** The keys of the scene that are down: a lock by a key hands the focus over while its key is still held. */
    private val keysDown = mutableSetOf<KeyCode>()
    private val keyDownFilter = EventHandler<KeyEvent> { keysDown += it.code }
    private val keyUpFilter = EventHandler<KeyEvent> { keysDown -= it.code }

    private val idleSettingListener = ChangeListener<Number> { _, _, _ -> idleLock.settingChanged() }
    private var idleOn = false

    /** The idle time is checked again when the tab's window gets the focus back, e.g. after the computer slept. */
    private val windowFocus: Subscription =
        root
            .sceneProperty()
            .flatMap { it.windowProperty() }
            .flatMap { it.focusedProperty() }
            .subscribe { focused -> if (focused == true) idleLock.check() }

    init {
        root.addEventFilter(KeyEvent.KEY_PRESSED, ::activity)
        root.addEventFilter(MouseEvent.MOUSE_PRESSED, ::activity)
        root.addEventFilter(ScrollEvent.SCROLL, ::activity)
        root.addEventFilter(KeyEvent.KEY_TYPED) { if (swallowTyped) it.consume() }
        root.addEventFilter(KeyEvent.KEY_RELEASED) { swallowTyped = false }
        root.sceneProperty().subscribe { old, new ->
            old?.removeEventFilter(KeyEvent.KEY_PRESSED, keyDownFilter)
            old?.removeEventFilter(KeyEvent.KEY_RELEASED, keyUpFilter)
            new?.addEventFilter(KeyEvent.KEY_PRESSED, keyDownFilter)
            new?.addEventFilter(KeyEvent.KEY_RELEASED, keyUpFilter)
            keysDown.clear()
        }
    }

    /** Counts the idle time while unlocked, by the setting as it changes. */
    fun follow() {
        if (isUnlocked() == idleOn) return
        idleOn = isUnlocked()
        if (idleOn) {
            settings.idleLockMinutes.addListener(idleSettingListener)
            idleLock.start()
        } else {
            settings.idleLockMinutes.removeListener(idleSettingListener)
            idleLock.stop()
        }
    }

    /**
     * Keeps out the characters of a key still held, e.g. the 'L' (an AltGr character on Linux and Windows) Lock All's
     * Ctrl+Alt+Shift+L types into the new focus.
     */
    fun swallowHeldKey() {
        swallowTyped = keysDown.isNotEmpty()
    }

    /** Stops the idle lock for good. */
    fun dispose() {
        idleLock.stop()
        windowFocus.unsubscribe()
        settings.idleLockMinutes.removeListener(idleSettingListener)
        idleOn = false
    }

    /**
     * A key press, mouse press or scroll in the tab. If the idle time had already passed (the computer slept) the tab
     * locks instead, and the event, meant for content that is gone, goes no further; nor do the characters a locking
     * key press types until it is released, so none lands in the password field.
     */
    private fun activity(event: Event) {
        if (event.eventType == KeyEvent.KEY_PRESSED) swallowTyped = false
        val wasUnlocked = isUnlocked()
        idleLock.activity()
        if (wasUnlocked && !isUnlocked()) {
            event.consume()
            swallowTyped = event.eventType == KeyEvent.KEY_PRESSED
        }
    }
}
