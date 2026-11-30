package dev.sluide.resourcemonitor.ui

import javafx.geometry.Side
import javafx.scene.chart.LineChart
import javafx.scene.chart.NumberAxis
import javafx.scene.chart.XYChart
import javafx.util.StringConverter
import java.time.Instant
import java.time.ZoneId

/** One of the Resource Monitor's line charts over time: x in epoch milliseconds, y from 0. FX thread only. */
internal class ResourceChart(
    title: String,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val xAxis =
        NumberAxis().apply {
            isAutoRanging = false
            tickLabelFormatter =
                object : StringConverter<Number>() {
                    override fun toString(value: Number): String = timeLabel(Instant.ofEpochMilli(value.toLong()), zone)

                    override fun fromString(text: String): Number = throw UnsupportedOperationException(text)
                }
        }

    // Not animated, as the chart passes its own animated (false) on to both axes; zero always in range by default.
    private val yAxis = NumberAxis()
    val chart =
        LineChart(xAxis, yAxis).apply {
            this.title = title
            animated = false
            createSymbols = false
            // A legend below the plot is hidden whenever it does not fit, which a quarter of the window often is not.
            legendSide = Side.RIGHT
        }

    /** Shows [data] over [time]; the lines are created on the first call and keep their nodes from then on. */
    fun show(
        data: ChartData,
        time: TimeRange,
    ) {
        if (chart.data.isEmpty()) {
            chart.data.setAll(data.series.map { line -> XYChart.Series<Number, Number>().apply { name = line.name } })
            // Only now: each change of the chart's series list resets the style classes of all their line nodes.
            for ((series, line) in chart.data.zip(data.series)) {
                if (line.dashed) series.node.styleClass += DASHED
            }
        }
        for ((series, line) in chart.data.zip(data.series)) {
            series.data.setAll(
                line.points.map { (at, value) ->
                    XYChart.Data<Number, Number>(at.toEpochMilli(), value)
                },
            )
        }
        val from = time.from.toEpochMilli().toDouble()
        val to = time.to.toEpochMilli().toDouble()
        xAxis.lowerBound = from
        xAxis.upperBound = to
        xAxis.tickUnit = (to - from) / TICKS
        val upper = data.yUpper
        yAxis.isAutoRanging = upper == null
        // A fixed axis keeps the default lower bound 0: a chart's axis is either always fixed or always auto-ranging.
        if (upper != null) {
            yAxis.upperBound = upper
            yAxis.tickUnit = upper / TICKS
        }
    }

    private companion object {
        const val DASHED = "dashed-series"
        const val TICKS = 5
    }
}
