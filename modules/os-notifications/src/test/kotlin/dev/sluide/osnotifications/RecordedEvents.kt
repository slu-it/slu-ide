package dev.sluide.osnotifications

import java.util.concurrent.CopyOnWriteArrayList

/** Records what reaches [CenterEvents], in order, as `answered(true, null)`, `settingsRead(2)`, `clicked(id)`. */
internal class RecordedEvents : CenterEvents {
    val calls = CopyOnWriteArrayList<String>()

    override fun answered(
        granted: Boolean,
        refusal: String?,
    ) {
        calls += "answered($granted, $refusal)"
    }

    override fun settingsRead(status: Long) {
        calls += "settingsRead($status)"
    }

    override fun clicked(identifier: String) {
        calls += "clicked($identifier)"
    }
}

/** Fills [event] as the native library does: every field, the text as UTF-8 and the rest of its field zeroed. */
internal fun fill(
    event: NativeEvent,
    kind: Int,
    number: Long = 0,
    granted: Int = 0,
    hasError: Int = 0,
    text: String = "",
) {
    event.kind = kind
    event.number = number
    event.granted = granted
    event.hasError = hasError
    event.text = text.toByteArray(Charsets.UTF_8).copyOf(EVENT_TEXT_SIZE)
}
