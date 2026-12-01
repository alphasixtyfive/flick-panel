package app.flickpanel.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.flickpanel.TrendState
import app.flickpanel.trendRefreshMillis
import app.flickpanel.config.TileSpec
import app.flickpanel.ha.Entity
import app.flickpanel.ha.GraphHistory
import app.flickpanel.ha.Link
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Date

private val initialTrend = TrendState()

@Composable
internal fun GraphTile(
    tile: TileSpec, label: String, entity: Entity?, link: Link, history: TrendState?,
    loadHistory: (String, Boolean) -> Unit, modifier: Modifier, compact: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val accent = tileAccentColour(tile.accent)
    val icon = tile.icon?.symbol ?: Icons.AutoMirrored.Rounded.ShowChart
    val state = history ?: initialTrend
    val graph = state.history?.takeIf { it.points.isNotEmpty() }
    val online = link == Link.ONLINE
    val message = state.message(online)
    val retry = online && state.failed
    val context = LocalContext.current
    val updated = remember(graph, context) { graph?.let { DateFormat.getTimeFormat(context).format(Date(it.end)) } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (online) LaunchedEffect(tile.entity, loadHistory, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                loadHistory(tile.entity, false)
                delay(trendRefreshMillis)
            }
        }
    }
    Surface(modifier, shape = panelCardShape, color = colors.surfaceContainer) {
        if (compact) {
            Row(
                Modifier.fillMaxSize().padding(
                    horizontal = tileContentPadding, vertical = informationTileVerticalPadding,
                ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TileIconBadge(icon, colors.surfaceContainer, tileAccentColour(tile.accent, colors.surfaceContainer))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        TileTitle(label, maxLines = 1)
                        val reading = displayValue(entity)
                        val summary = when {
                            message == null -> reading
                            entity?.available == true -> "$reading · $message"
                            else -> message
                        }
                        TileStatus(summary, maxLines = 1)
                    }
                }
                if (graph != null) {
                    Sparkline(graph, accent, Modifier.weight(.45f).height(36.dp), updated.takeIf { message != null })
                }
                if (retry) TrendRetry(label, state.refreshing) { loadHistory(tile.entity, true) }
            }
        } else {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = tileContentPadding, vertical = informationTileVerticalPadding),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                InformationTileHeader(label, icon, colors.surfaceContainer, tile.accent) {
                    if (graph != null) {
                        val window = if (message != null && updated != null) "Updated $updated" else "6 h"
                        Text(window, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    }
                }
                if (message == null) {
                    GraphReading(entity, prominent = true)
                    if (graph != null) Sparkline(graph, accent, Modifier.fillMaxWidth().height(38.dp))
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            GraphReading(entity)
                            TileStatus(message, maxLines = 1)
                        }
                        if (graph != null) Sparkline(graph, accent, Modifier.weight(.65f).height(32.dp), updated)
                        if (retry) TrendRetry(label, state.refreshing) { loadHistory(tile.entity, true) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrendRetry(label: String, refreshing: Boolean, retry: () -> Unit) {
    TextButton(onClick = retry, enabled = !refreshing, modifier = Modifier.heightIn(min = 48.dp).semantics {
        contentDescription = "Retry history for $label"
    }) { Text("Retry", maxLines = 1) }
}

@Composable
private fun GraphReading(entity: Entity?, prominent: Boolean = false) {
    val value = remember(entity) { displayValue(entity, includeUnit = false) }
    if (entity?.available != true) {
        TileStatus(value, maxLines = 1)
        return
    }
    val type = MaterialTheme.typography
    val valueStyle = if (prominent) type.headlineSmall else type.titleLarge
    val unitColour = MaterialTheme.colorScheme.onSurfaceVariant
    val unit = entity.unit
    Text(
        buildAnnotatedString {
            append(value)
            if (unit.isNotBlank()) withStyle(SpanStyle(color = unitColour, fontSize = type.bodyMedium.fontSize)) {
                append(" ")
                append(unit)
            }
        },
        style = valueStyle.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "'tnum'"),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Sparkline(history: GraphHistory, accent: Color, modifier: Modifier, staleTime: String? = null) {
    Spacer(modifier.semantics {
        contentDescription = if (staleTime == null) "Last six hours" else "History last updated $staleTime"
    }.drawWithCache {
        val points = history.points
        val low = points.minOf { it.value }
        val high = points.maxOf { it.value }
        val span = high - low
        val elapsed = (history.end - history.start).coerceAtLeast(1)
        val inset = minOf(4.dp.toPx(), size.width / 2, size.height / 2)
        val right = size.width - inset
        val bottom = size.height - inset
        val curve = Path()
        var start = 0f
        var lastY = 0f
        for ((index, point) in points.withIndex()) {
            val time = ((point.time.toDouble() - history.start) / elapsed).coerceIn(0.0, 1.0).toFloat()
            val x = inset + time * (right - inset)
            val level = when {
                span == 0.0 -> .5
                span.isFinite() -> (point.value - low) / span
                else -> (point.value / 2 - low / 2) / (high / 2 - low / 2)
            }.toFloat()
            lastY = bottom - level * (bottom - inset)
            if (index == 0) {
                start = x
                curve.moveTo(x, lastY)
            } else curve.lineTo(x, lastY)
        }
        curve.lineTo(right, lastY)
        val fill = Path().apply {
            addPath(curve)
            lineTo(right, bottom)
            lineTo(start, bottom)
            close()
        }
        val wash = Brush.verticalGradient(listOf(accent.copy(alpha = .22f), Color.Transparent))
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        onDrawBehind {
            drawPath(fill, wash)
            drawPath(curve, accent, style = stroke)
            drawCircle(accent, 2.75.dp.toPx(), Offset(right, lastY))
        }
    })
}
