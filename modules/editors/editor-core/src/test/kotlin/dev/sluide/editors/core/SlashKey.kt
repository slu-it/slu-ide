package dev.sluide.editors.core

import dev.sluide.editors.core.code.TOGGLE_COMMENT
import javafx.scene.input.KeyCode
import org.testfx.util.WaitForAsyncUtils

/**
 * The key that types `/` on this keyboard layout and whether it needs Shift (Shift+7 on some), as [TOGGLE_COMMENT]
 * matches it; `null` where the platform cannot tell: macOS maps characters to keys only after real key presses.
 */
internal fun slashKey(): Pair<KeyCode, Boolean>? =
    WaitForAsyncUtils
        .asyncFx<Pair<KeyCode, Boolean>?> {
            KeyCode.entries.firstNotNullOfOrNull { code ->
                listOf(false, true)
                    .firstOrNull { shift -> TOGGLE_COMMENT.match(keyPress(code, shift, shortcut = true)) }
                    ?.let { code to it }
            }
        }.get()
