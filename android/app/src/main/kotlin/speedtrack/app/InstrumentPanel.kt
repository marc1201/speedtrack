package speedtrack.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import speedtrack.logic.TravelInstruments

/**
 * The row under the speed, as App/InstrumentPanel.swift draws it: a compass with the direction of
 * travel, the altitude and its climb, and how much the speed changes in a minute. Its texts are
 * the nearest to iOS's caption, headline and subheadline.
 */
@Composable
fun InstrumentPanel(shown: TravelInstruments.Shown, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val captionStyle = MaterialTheme.typography.bodySmall
    val valueStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
    val detailStyle = MaterialTheme.typography.bodyMedium
    // 36 at the default text size, as on iOS, and growing as the value's text does.
    val dial = with(LocalDensity.current) { 36.dp * (valueStyle.fontSize.toDp().value / valueStyle.fontSize.value) }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val direction = if (shown.directionIsCurrent) primary else secondary
        Column(
            Modifier.weight(1f).clearAndSetSemantics {
                contentDescription = "Direction"
                stateDescription = shown.direction
            },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // As tall as the caption and value beside it, so the line under the dial lines up with
            // theirs at every text size.
            Box(contentAlignment = Alignment.Center) {
                Column(Modifier.alpha(0f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    PanelText("0", captionStyle, secondary)
                    PanelText("0", valueStyle, secondary)
                }
                CompassDial(shown.course, needle = direction, ring = secondary, diameter = dial)
            }
            PanelText(shown.direction, detailStyle, direction)
        }
        for (column in instrumentColumns(shown)) {
            Column(
                Modifier.weight(1f).semantics(mergeDescendants = true) {},
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                PanelText(column.caption, captionStyle, secondary)
                PanelText(column.value, valueStyle, if (column.isCurrent) primary else secondary)
                // An empty detail keeps its line, so nothing in the row moves when one appears.
                PanelText(column.detail.ifEmpty { " " }, detailStyle, secondary)
            }
        }
    }
}

/** One line of the row, as on iOS: it shrinks to 60 % to fit, and only beyond that is it cut. */
@Composable
private fun PanelText(text: String, style: TextStyle, color: Color) {
    Text(
        text,
        color = color,
        autoSize = TextAutoSize.StepBased(minFontSize = style.fontSize * 0.6f, maxFontSize = style.fontSize),
        overflow = TextOverflow.Ellipsis,
        maxLines = 1,
        style = style.copy(fontFeatureSettings = "tnum"),
    )
}

/**
 * A compass with north up and a needle along the direction of travel, or none without one. It
 * grows with the text, a little shorter than a caption and a value, which set its row's height.
 * The needle is drawn after iOS's symbol location.north.fill.
 */
@Composable
private fun CompassDial(course: Double?, needle: Color, ring: Color, diameter: Dp) {
    Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val line = 1.5.dp.toPx()
            drawCircle(ring, radius = (size.minDimension - line) / 2, style = Stroke(line))
        }
        BasicText(
            "N",
            Modifier.offset(y = -diameter * 0.31f),
            style = TextStyle(
                color = ring,
                fontSize = with(LocalDensity.current) { (diameter * 0.23f).toSp() },
                fontWeight = FontWeight.Bold,
            ),
        )
        if (course != null) {
            // Clockwise from north, as the course counts.
            Canvas(Modifier.size(diameter * 0.36f).rotate(course.toFloat())) {
                val arrow = Path().apply {
                    moveTo(size.width * 0.5f, 0f)
                    lineTo(size.width * 0.9f, size.height)
                    lineTo(size.width * 0.5f, size.height * 0.75f)
                    lineTo(size.width * 0.1f, size.height)
                    close()
                }
                drawPath(arrow, needle)
            }
        }
    }
}
