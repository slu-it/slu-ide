package dev.sluide.testruns.editor

import javafx.animation.PauseTransition
import kotlin.time.Duration

/** Runs [action] on the FX thread after [delay], unless the handle is closed first. */
fun fxDelay(
    delay: Duration,
    action: () -> Unit,
): AutoCloseable {
    val pause = PauseTransition(javafx.util.Duration.millis(delay.inWholeMilliseconds.toDouble()))
    pause.setOnFinished { action() }
    pause.play()
    return AutoCloseable { pause.stop() }
}
