package app.flickpanel.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.flickpanel.ha.Entity
import app.flickpanel.ha.WeatherReading
import app.flickpanel.ha.weather

@Composable
internal fun WeatherTile(label: String, entity: Entity?, modifier: Modifier) {
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val reading = entity?.weather()
    Surface(modifier, shape = panelCardShape, color = surface) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = tileContentPadding, vertical = informationTileVerticalPadding),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            InformationTileHeader(label, weatherIcon(entity?.state), surface)
            if (reading == null) TileStatus("Unavailable")
            else {
                reading.temperatureLabel()?.let { TileValue(it) }
                TileStatus(reading.condition, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun WeatherSummary(entity: Entity?, prominent: Boolean) {
    val reading = entity?.weather() ?: return
    val icon = weatherIcon(entity.state)
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val gap = if (prominent) 12.dp else 8.dp
    val temperatureStyle = if (prominent) type.displaySmall else type.titleLarge
    Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, reading.condition, tint = colors.primary, modifier = Modifier.size(if (prominent) 38.dp else 23.dp))
        reading.temperatureLabel()?.let { Text(it, style = temperatureStyle, maxLines = 1) }
    }
}

private fun WeatherReading.temperatureLabel(): String? =
    temperature?.let { formatNumber(it, 0) + unit.ifEmpty { "°" } }

private fun weatherIcon(state: String?): ImageVector = when (state) {
    "sunny" -> Icons.Rounded.WbSunny
    "clear-night" -> Icons.Rounded.NightsStay
    "partlycloudy" -> Icons.Rounded.WbCloudy
    "lightning", "lightning-rainy" -> Icons.Rounded.Thunderstorm
    "rainy", "pouring" -> Icons.Rounded.Umbrella
    "windy", "windy-variant" -> Icons.Rounded.Air
    else -> Icons.Rounded.Cloud
}
