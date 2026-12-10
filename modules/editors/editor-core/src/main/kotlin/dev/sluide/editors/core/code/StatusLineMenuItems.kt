package dev.sluide.editors.core.code

import dev.sluide.editors.core.StatusMetric
import javafx.collections.ObservableSet
import javafx.collections.SetChangeListener
import javafx.scene.control.CheckMenuItem

/**
 * The check items of the status line's menu (ADR 0213), one per [StatusMetric] in its order, checked while the metric
 * is not in [hidden]: unchecking one adds it, checking removes it, and a change of [hidden] from elsewhere (another
 * view's menu) checks the items again. [changed] gets the hidden metrics now and after every change, until [dispose]
 * stops following [hidden], which may outlive the line. FX thread.
 */
internal class StatusLineMenuItems(
    private val hidden: ObservableSet<StatusMetric>,
    private val changed: (Set<StatusMetric>) -> Unit,
) {
    val items: List<CheckMenuItem> =
        StatusMetric.entries.map { metric ->
            CheckMenuItem(menuText(metric)).apply {
                selectedProperty().addListener { _, _, shown -> if (shown) hidden -= metric else hidden += metric }
            }
        }

    private val listener = SetChangeListener<StatusMetric> { show() }

    init {
        hidden.addListener(listener)
        show()
    }

    /** Stops following [hidden]. */
    fun dispose() = hidden.removeListener(listener)

    private fun show() {
        val now = hidden.toSet()
        for ((metric, item) in StatusMetric.entries.zip(items)) item.isSelected = metric !in now
        changed(now)
    }
}

/** The item of [metric] in the status line's menu. */
private fun menuText(metric: StatusMetric) =
    when (metric) {
        StatusMetric.CARET -> "Caret Position"
        StatusMetric.WORDS -> "Words"
        StatusMetric.CHARACTERS -> "Characters"
        StatusMetric.LINES -> "Lines"
        StatusMetric.SIZE -> "File Size"
        StatusMetric.ENCODING -> "Encoding"
        StatusMetric.LINE_ENDINGS -> "Line Endings"
    }
