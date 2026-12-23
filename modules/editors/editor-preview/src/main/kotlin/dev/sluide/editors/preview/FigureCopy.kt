package dev.sluide.editors.preview

import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt

/** The scale a drawing or SVG is copied at, if it fits the limits there. */
private const val COPY_SCALE = 2.0

/** By how much a scale is lowered while the rounded pixels are over the limits. */
private const val SHRINK = 0.9999

/** The pixels of a drawing of [width] × [height] at [scale]: rounded, at least one a side. */
internal fun pixelSize(
    width: Double,
    height: Double,
    scale: Double,
): Pair<Long, Long> = (width * scale).roundToLong().coerceAtLeast(1) to (height * scale).roundToLong().coerceAtLeast(1)

/** The scale to copy at: 1 for a bitmap, else 2 or the largest that stays within the limits; null: a bitmap over them. */
internal fun copyScale(
    width: Double,
    height: Double,
    kind: FigureKind,
): Double? {
    fun fits(scale: Double) = pixelSize(width, height, scale).let { (w, h) -> !exceedsLimits(w, h) }
    if (kind == FigureKind.BITMAP) return 1.0.takeIf(::fits)
    val side = WebViewSvgRasterizer.MAX_SIDE
    var scale =
        minOf(COPY_SCALE, side / width, min(side / height, sqrt(WebViewSvgRasterizer.MAX_PIXELS / width / height)))
    // Rounding to whole pixels can go over the limit that the scale meets exactly.
    while (!fits(scale)) scale *= SHRINK
    return scale
}
