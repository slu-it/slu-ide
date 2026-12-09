package dev.sluide.editors.table

import dev.sluide.editors.preview.BuiltPage
import org.jsoup.Jsoup

/**
 * The page [html] of a table preview as a [BuiltPage] ([dev.sluide.editors.preview.Preview.build]): live updates load
 * `html` whole (RELOAD), so the [frame] only names the format, the same for every text, and the body is the page's.
 */
internal fun tablePage(
    html: String,
    frame: String,
): BuiltPage = BuiltPage(html, frame, Jsoup.parse(html).body().html())
