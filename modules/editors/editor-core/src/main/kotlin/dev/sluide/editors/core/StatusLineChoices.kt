package dev.sluide.editors.core

import dev.sluide.projectdata.ProjectDataStore
import javafx.collections.FXCollections
import javafx.collections.ObservableSet
import javafx.collections.SetChangeListener
import tools.jackson.databind.node.ArrayNode
import tools.jackson.databind.node.ObjectNode

/**
 * Where an item an extension adds to the status line below a file editor's text goes (ADR 0213): [PLACE] on the left,
 * after the caret position (where in the text the caret is, e.g. the key path of JSON/YAML); [SOURCE] on the right,
 * before the metrics (what the file is or comes from, e.g. its schema or Python project).
 */
enum class StatusZone { PLACE, SOURCE }

/** The core items of a file editor's status line (ADR 0213), in the order they show from left to right. */
enum class StatusMetric { CARET, WORDS, CHARACTERS, LINES, SIZE, ENCODING, LINE_ENDINGS }

/**
 * Window service (ADR 0070): which [StatusMetric]s the status lines of the window's file editors hide, chosen in the
 * status line's context menu. One instance may serve every window, so that a choice applies to all of them at once.
 * FX thread.
 */
interface StatusLineChoices {
    /** The metrics hidden; status lines follow its changes live. */
    val hidden: ObservableSet<StatusMetric>
}

/**
 * The [StatusLineChoices] of the user, in the field `statusLine` of `shared.json` (ADR 0101, 0213):
 * `{"hidden": ["LINE_ENDINGS", ...]}`. Read once, on the first access of [hidden] (making it does no I/O); names that
 * are no [StatusMetric] are ignored, a field of another shape reads as nothing hidden. Every change of [hidden] is
 * written at once (a small file, as `SavedColors` does), only the hidden metrics: none removes the field. FX thread.
 */
class SharedStatusLineChoices(
    private val store: ProjectDataStore,
) : StatusLineChoices {
    override val hidden: ObservableSet<StatusMetric> by lazy(LazyThreadSafetyMode.NONE) {
        FXCollections.observableSet(read().toHashSet()).apply { addListener(SetChangeListener { write() }) }
    }

    private fun read(): List<StatusMetric> {
        val field = store.readShared()?.get(FIELD) as? ObjectNode ?: return emptyList()
        val names = field.get(HIDDEN) as? ArrayNode ?: return emptyList()
        return names
            .filter { it.isString }
            .mapNotNull { name -> StatusMetric.entries.firstOrNull { it.name == name.asString() } }
    }

    private fun write() {
        val names = StatusMetric.entries.filter { it in hidden }
        store.updateShared { root ->
            if (names.isEmpty()) {
                root.remove(FIELD)
            } else {
                root.putObject(FIELD).putArray(HIDDEN).apply { names.forEach { add(it.name) } }
            }
        }
    }

    private companion object {
        const val FIELD = "statusLine"
        const val HIDDEN = "hidden"
    }
}
