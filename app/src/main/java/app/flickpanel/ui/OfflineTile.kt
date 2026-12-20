package app.flickpanel.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.flickpanel.config.TileKind
import app.flickpanel.ha.Entity
import app.flickpanel.ha.fanSpeed

internal fun lastReading(kind: TileKind, entity: Entity?): String? {
    if (entity == null || !entity.available) return null
    return when (kind) {
        TileKind.VALUE, TileKind.NUMBER, TileKind.TREND -> if (
            entity.domain in setOf("sensor", "number", "input_number") && entity.numberValue != null
        ) displayValue(entity) else null
        TileKind.PERCENTAGE -> entity.percentageReading?.let { "${formatNumber(it.toDouble(), 1)}%" }
        TileKind.COVER -> if (entity.domain == "cover") entity.coverStatus() else null
        TileKind.CLIMATE -> if (entity.domain == "climate") {
            entity.attributes.optDouble("current_temperature").takeIf(Double::isFinite)?.let { "${formatNumber(it, 1)}°" }
        } else null
        TileKind.SLIDER, TileKind.FAN, TileKind.TOGGLE -> when {
            entity.domain !in setOf("light", "switch", "fan", "input_boolean") -> null
            entity.state == "off" -> "Off"
            entity.state != "on" -> null
            else -> (entity.fanSpeed ?: entity.brightness)?.let { "$it%" } ?: "On"
        }
        else -> null
    }
}

@Composable
internal fun OfflineTile(label: String, value: String?, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.semantics(mergeDescendants = true) {
        disabled()
        stateDescription = if (value == null) "Unavailable" else "Last known $value"
    }, shape = panelCardShape, color = colors.surfaceContainer, contentColor = colors.onSurface) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (value == null) Icons.Rounded.LinkOff else Icons.Rounded.History, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            TileTitle(label, Modifier.weight(1f), maxLines = 1)
            if (value != null) {
                if (value.any(Char::isDigit)) TileValue(value, color = colors.onSurface)
                else TileTitle(value, maxLines = 1)
            }
        }
    }
}
