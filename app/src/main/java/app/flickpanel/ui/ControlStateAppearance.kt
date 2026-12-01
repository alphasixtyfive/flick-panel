package app.flickpanel.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Fence
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.ToggleOff
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import app.flickpanel.config.TileAccent
import app.flickpanel.ha.CoverAction
import app.flickpanel.ha.Entity

internal data class ControlStateAppearance(val icon: ImageVector, val accent: TileAccent? = null)

internal fun powerAppearance(domain: String, on: Boolean, available: Boolean, icon: ImageVector? = null): ControlStateAppearance {
    val base = icon ?: when (domain) {
        "light" -> Icons.Rounded.Lightbulb
        "fan" -> Icons.Rounded.Air
        else -> Icons.Rounded.PowerSettingsNew
    }
    val symbol = when {
        base != Icons.Rounded.Lightbulb && base != Icons.Rounded.Air && base != Icons.Rounded.PowerSettingsNew -> base
        !available -> Icons.Rounded.LinkOff
        base == Icons.Rounded.Lightbulb -> if (on) base else Icons.Outlined.Lightbulb
        base == Icons.Rounded.Air && on -> base
        on -> Icons.Rounded.ToggleOn
        else -> Icons.Rounded.ToggleOff
    }
    return ControlStateAppearance(symbol, TileAccent.GREEN.takeIf { on && available })
}

internal fun gateAppearance(live: Entity?, pending: String?, icon: ImageVector? = null): ControlStateAppearance {
    val state = when (pending) {
        CoverAction.OPEN.progress -> "opening"
        CoverAction.CLOSE.progress -> "closing"
        else -> live?.state
    }
    val (symbol, accent) = when (state) {
        "open" -> OpenGate to TileAccent.AMBER
        "closed" -> Icons.Rounded.Fence to TileAccent.TEAL
        "opening" -> Icons.Rounded.OpenInFull to TileAccent.BLUE
        "closing" -> Icons.Rounded.CloseFullscreen to TileAccent.BLUE
        else -> Icons.Rounded.LinkOff to null
    }
    return ControlStateAppearance(icon?.takeUnless { it == Icons.Rounded.Fence } ?: symbol, accent)
}

@Composable
internal fun controlStateColour(accent: TileAccent?, surface: Color, fill: Color = surface): Color {
    val colors = MaterialTheme.colorScheme
    val neutral = colors.onSurfaceVariant
    val fallback = if (minOf(contrastRatio(neutral, surface), contrastRatio(neutral, fill)) >= 4.5f) {
        neutral
    } else colors.onSurface
    return if (accent == null) fallback else accentInk(accent, surface, fallback, fill, minimumContrast = 4.5f)
}

private val OpenGate by lazy {
    ImageVector.Builder("OpenGate", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(3f, 5f)
            lineTo(3f, 20f)
            moveTo(21f, 5f)
            lineTo(21f, 20f)
            moveTo(3f, 9f)
            lineTo(8f, 6f)
            lineTo(8f, 16f)
            lineTo(3f, 18f)
            moveTo(21f, 9f)
            lineTo(16f, 6f)
            lineTo(16f, 16f)
            lineTo(21f, 18f)
        }
    }.build()
}
