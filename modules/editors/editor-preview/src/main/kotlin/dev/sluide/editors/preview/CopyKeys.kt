package dev.sluide.editors.preview

import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination
import javafx.scene.input.KeyEvent
import javafx.scene.web.WebView
import netscape.javascript.JSException

/** With Control and with Command on every platform: which of them WebKit copies at is its own affair. */
private val COPY_KEYS =
    listOf(KeyCode.C, KeyCode.INSERT).flatMap {
        listOf(
            KeyCodeCombination(it, KeyCombination.CONTROL_DOWN),
            KeyCodeCombination(it, KeyCombination.META_DOWN),
        )
    }

/** Whether this key press is one that WebKit may copy the selection of a page at. */
internal fun KeyEvent.isCopyKey() = COPY_KEYS.any { it.match(this) }

/**
 * Keeps the copy keys from the page while nothing is selected in it. WebKit's own copy then ends the whole process (seen
 * on Linux with JavaFX 27: no selection at all, as in a page just opened, or the focus on a button) or, with only a
 * caret, as after a click, empties the clipboard (ADR 0017). Every web view that can get the focus needs this, or a
 * filter of its own that takes the keys. FX thread.
 */
fun WebView.guardCopyKeys() {
    addEventFilter(KeyEvent.KEY_PRESSED) { if (it.isCopyKey() && !hasSelection()) it.consume() }
}

/** Whether WebKit's copy would find something; not if the page cannot be asked. */
private fun WebView.hasSelection() =
    try {
        engine.executeScript(HAS_SELECTION) == true
    } catch (_: JSException) {
        false
    }

/**
 * WebKit copies from the frame that has the focus, so that one is asked. It is the active element of the page around it,
 * which stays the active one when the focus goes back to that page. A frame that cannot be asked (another origin, an
 * `embed`) has no selection. The prototype's `getSelection`, since a page may have a function or an element of that name.
 *
 * What counts is what can be copied, text or an image: a range of something hidden or `user-select: none` is as bad as
 * none. `isCollapsed` would not do, it is true for the selection in a text field, nor would the range alone: a selection
 * from the page into a shadow root has none. A frame in a closed shadow root cannot be told (ADR 0017).
 */
private const val HAS_SELECTION = """
(function () {
  var page = document;
  for (;;) {
    var active = page.activeElement;
    while (active && active.shadowRoot && active.shadowRoot.activeElement) active = active.shadowRoot.activeElement;
    if (!active || !('contentDocument' in active || active.localName === 'embed')) break;
    if (!active.contentDocument) return false;
    if (!active.contentDocument.hasFocus()) break;
    page = active.contentDocument;
  }
  var selection = Document.prototype.getSelection.call(page);
  if (!selection) return false;
  if (selection.toString() !== '') return true;
  if (selection.type !== 'Range' || !selection.rangeCount) return false;
  var range = selection.getRangeAt(0);
  return Array.prototype.some.call(page.querySelectorAll('img'), function (image) {
    var style = getComputedStyle(image);
    return range.intersectsNode(image) && image.getClientRects().length > 0 &&
      style.visibility === 'visible' && style.webkitUserSelect !== 'none';
  });
})()
"""
