package dev.sluide.testruns.editor

/** The ▶ marks of one editor by 0-based line; a listener hears the marks before when they changed. FX thread. */
class RunMarks<T : Any> {
    /** The mark of each marked line, empty at first; setting an equal map tells nobody. */
    var marks: Map<Int, T> = emptyMap()
        set(value) {
            val before = field
            field = value
            if (value != before) listeners.toList().forEach { it(before) }
        }

    private val listeners = mutableListOf<(before: Map<Int, T>) -> Unit>()

    /** Calls [listener] with the marks before whenever the [marks] changed, until the handle is closed. */
    fun onChanged(listener: (before: Map<Int, T>) -> Unit): AutoCloseable {
        listeners += listener
        return AutoCloseable { listeners -= listener }
    }
}
