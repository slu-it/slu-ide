package dev.sluide.editors.core.code

import javafx.beans.binding.Bindings
import javafx.beans.binding.BooleanBinding
import javafx.beans.property.SimpleObjectProperty
import javafx.beans.value.ObservableBooleanValue
import javafx.scene.layout.VBox
import org.fxmisc.richtext.CodeArea
import org.reactfx.Subscription
import java.time.Duration
import java.util.Locale

/**
 * Whether the text of [area] has a line of more than [MAX_WRAP_LINE] characters ([tooLong]), which wrapping lays out
 * in time quadratic in them (ADR 0199): the area is then shown unwrapped. An edit that makes such a line sets it at
 * once, before the area is laid out, measuring only the lines it touched ([longLineTouchedBy]); once edits pause for
 * [pause], the whole text is looked at again, which finds the first such line or none. The text, too, is taken as an
 * edit: created before [area] has one. [showBanner] says which line. FX thread.
 */
internal class LongLineWrap(
    private val area: CodeArea,
    pause: Duration = LONG_LINE_PAUSE,
) {
    /** The first line that is too long to wrap, if any; the one an edit made, until edits pause. */
    private val longLine = SimpleObjectProperty<LongLine?>(null)

    /** Whether a line is too long to wrap. */
    val tooLong: BooleanBinding = longLine.isNotNull

    /** Whether the banner of [showBanner] shows; held here, as bindings listen to what they depend on only weakly. */
    private var bannerShown: BooleanBinding? = null

    private var subscription: Subscription =
        Subscription.multi(
            area.multiPlainChanges().subscribe { changes ->
                if (longLine.get() == null) longLine.set(area.content.longLineTouchedBy(changes))
            },
            area.multiPlainChanges().successionEnds(pause).subscribe { longLine.set(firstLongLine(area.text)) },
        )

    /**
     * Shows a banner in [banners] saying which line is too long while there is one and [wrapping] (the switch of soft
     * wrap) is on, until [dispose].
     */
    fun showBanner(
        banners: VBox,
        wrapping: ObservableBooleanValue,
    ) {
        val banner =
            banner(
                Bindings.createStringBinding(
                    {
                        longLine.get()?.let {
                            "Soft wrap is off in this file: line ${grouped(it.line + 1)} has ${grouped(it.length)} " +
                                "characters."
                        }
                    },
                    longLine,
                ),
            ).apply { styleClass += "long-line-banner" }
        val shown = Bindings.and(wrapping, tooLong).also { bannerShown = it }
        val showing =
            shown.subscribe { show ->
                banners.children -= banner
                if (show) banners.children += banner
            }
        subscription = subscription.and(showing::unsubscribe)
    }

    /** Stops following the text and the switch. */
    fun dispose() = subscription.unsubscribe()
}

/** [number] with its thousands grouped by commas, whatever the locale. */
private fun grouped(number: Int): String = String.format(Locale.ROOT, "%,d", number)

/** How long edits pause before the whole text is looked at again for a line too long to wrap. */
private val LONG_LINE_PAUSE = Duration.ofMillis(300)
