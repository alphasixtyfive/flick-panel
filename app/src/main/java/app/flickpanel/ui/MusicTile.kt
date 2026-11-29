package app.flickpanel.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.flickpanel.PanelViewModel
import app.flickpanel.config.TileAccent
import app.flickpanel.ha.Entity
import app.flickpanel.ha.PlaybackProgress
import app.flickpanel.ha.playbackProgress

@Composable
internal fun MusicTile(
    label: String, entity: Entity?, pending: String?, available: Boolean, model: PanelViewModel, modifier: Modifier,
    accent: TileAccent?, icon: ImageVector? = null,
) {
    val playback = MusicPlayback(label, entity, available, pending)
    val artwork = rememberPanelImage(playback.artworkUrl, model::cachedArtwork, model::loadArtwork)
    MiniPlayerTile(playback, artwork, modifier, accent, icon) {
        entity?.let { model.openMusic(it.id) }
    }
}

@Composable
internal fun MiniPlayerTile(
    playback: MusicPlayback, artwork: ImageBitmap?, modifier: Modifier, accent: TileAccent?,
    icon: ImageVector? = null, open: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surface = if (accent == null && playback.available) colors.secondaryContainer else tileContainerColour(accent)
    val tint = tileAccentColour(accent, surface)
    Surface(
        onClick = open,
        enabled = playback.available,
        modifier = modifier.semantics { if (playback.available) onClick(label = "Open music player", action = null) },
        shape = panelCardShape,
        color = surface,
        contentColor = if (accent == null && playback.available) colors.onSecondaryContainer else colors.onSurface,
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = tileContentPadding, vertical = 10.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                MusicArtwork(artwork, Modifier.size(tileIconSize), fallbackSize = 28.dp,
                    fallbackIcon = icon ?: Icons.Rounded.Speaker, fallbackTint = tint)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    TileTitle(playback.speaker, maxLines = 1)
                    CompactControlStatus(playback.tileDetail)
                }
            }
            playback.current?.playbackProgress()?.let { MiniPlayerProgress(it, tint) }
        }
    }
}

@Composable
private fun MiniPlayerProgress(timeline: PlaybackProgress, tint: Color) {
    val now = playbackClock(timeline.advancingSince)
    val progress = (timeline.positionAt(now) / timeline.duration).toFloat()
    LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier.fillMaxWidth().padding(top = 5.dp).height(4.dp)
            .semantics { contentDescription = "Playback progress" },
        color = tint,
        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}
