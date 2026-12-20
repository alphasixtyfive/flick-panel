package app.flickpanel.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.LayoutInflater
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.flickpanel.R
import app.flickpanel.camera.CameraFrameWatchdog
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

private const val cameraLiveOffsetMillis = 1_000L
private const val playlistHeadroomMillis = 2_000L
private const val startupSeekThresholdMillis = 2_000L

@androidx.annotation.OptIn(UnstableApi::class)
@SuppressLint("InflateParams") // AndroidView supplies the parent and layout parameters.
@Composable
internal fun CameraPlayer(
    stream: HttpUrl,
    transport: OkHttpClient,
    fillVideo: Boolean,
    audioEnabled: Boolean,
    modifier: Modifier,
    onAspectRatio: (Float) -> Unit,
    onAudioAvailable: (Boolean) -> Unit,
    onStatus: (CameraStatus) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var player by remember(stream, transport) { mutableStateOf<ExoPlayer?>(null) }
    val reportAspectRatio by rememberUpdatedState(onAspectRatio)
    val reportAudioAvailable by rememberUpdatedState(onAudioAvailable)
    val reportStatus by rememberUpdatedState(onStatus)
    val playAudio by rememberUpdatedState(audioEnabled)

    LifecycleResumeEffect(stream, transport) {
        val active = createCameraPlayer(context, stream, transport)
        val startedAt = SystemClock.elapsedRealtime()
        active.volume = if (playAudio) 1f else 0f
        val playback = CameraHlsPlayback()
        val frames = CameraFrameWatchdog(startedAt)
        var deadline: Job? = null
        var failed = false

        fun fail() {
            if (failed) return
            failed = true
            deadline?.cancel()
            reportStatus(CameraStatus.UNAVAILABLE)
        }

        fun recover(restart: Boolean): Boolean {
            if (failed || !playback.beginRecovery()) return false
            frames.restarting(SystemClock.elapsedRealtime())
            if (playback.hasFrame) reportStatus(CameraStatus.RECONNECTING)
            if (restart) active.stop()
            active.seekToDefaultPosition()
            active.prepare()
            return true
        }

        val listener = object : Player.Listener {
            private val window = Timeline.Window()
            private var checkedStartupPosition = false

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                val index = active.currentMediaItemIndex
                if (failed || checkedStartupPosition || playback.hasFrame || index !in 0 until timeline.windowCount) return
                timeline.getWindow(index, window)
                if (!window.isLive || !window.isDynamic || !window.isSeekable || window.durationMs <= 0L) return
                checkedStartupPosition = true
                // A playlist start tag or a skewed program clock can still place Media3 far behind the newest media.
                val start = nearerCameraHlsStart(window.durationMs, window.defaultPositionMs, active.currentPosition)
                if (start != null) {
                    Log.i("FlickPanelCamera", "hls_start_forward_ms=${start - active.currentPosition}")
                    active.seekTo(start)
                }
            }

            override fun onRenderedFirstFrame() {
                if (failed) return
                frames.rendered(SystemClock.elapsedRealtime())
                if (playback.frameRendered()) {
                    val offset = active.currentLiveOffset.takeUnless { it == C.TIME_UNSET }
                    val behind = active.duration.takeUnless { it == C.TIME_UNSET }
                        ?.let { (it - active.currentPosition).coerceAtLeast(0) }
                    Log.i("FlickPanelCamera", "hls_first_frame startup_ms=${SystemClock.elapsedRealtime() - startedAt} live_offset_ms=$offset playlist_behind_ms=$behind")
                }
                reportStatus(CameraStatus.LIVE)
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (!failed) reportAudioAvailable(tracks.isTypeSelected(C.TRACK_TYPE_AUDIO))
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (!failed && videoSize.width > 0 && videoSize.height > 0) {
                    reportAspectRatio(videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (failed) return
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && recover(restart = false)) return
                Log.w("FlickPanelCamera", error.errorCodeName)
                fail()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (failed) return
                when (playbackState) {
                    Player.STATE_IDLE -> Unit
                    Player.STATE_ENDED -> fail()
                    Player.STATE_BUFFERING -> if (playback.hasFrame) reportStatus(CameraStatus.RECONNECTING)
                    // Startup and live-window recovery both require a rendered frame.
                    Player.STATE_READY -> if (!playback.waitingForFrame) reportStatus(CameraStatus.LIVE)
                }
            }
        }
        active.addListener(listener)
        active.setVideoFrameMetadataListener { timestamp, _, _, _ ->
            frames.frame(timestamp, SystemClock.elapsedRealtime())
        }
        player = active
        reportStatus(CameraStatus.CONNECTING)
        deadline = scope.launch {
            frames.awaitHlsFailure(SystemClock::elapsedRealtime) { recover(restart = true) }
            Log.w("FlickPanelCamera", "hls_playback_timeout")
            fail()
        }
        active.prepare()
        active.playWhenReady = true

        onPauseOrDispose {
            deadline?.cancel()
            active.removeListener(listener)
            active.release()
            reportAudioAvailable(false)
            player = null
        }
    }
    val active = player ?: return
    SideEffect { active.volume = if (audioEnabled) 1f else 0f }
    AndroidView(
        factory = { LayoutInflater.from(it).inflate(R.layout.camera_player, null) as PlayerView },
        update = {
            it.resizeMode = if (fillVideo) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
            it.player = active
        },
        onRelease = { it.player = null },
        modifier = modifier,
    )
}

internal class CameraHlsPlayback {
    var hasFrame = false
        private set
    private var recovering = false

    val waitingForFrame get() = !hasFrame || recovering

    fun frameRendered(): Boolean {
        val firstFrame = !hasFrame
        hasFrame = true
        recovering = false
        return firstFrame
    }

    fun beginRecovery(): Boolean {
        if (recovering) return false
        recovering = true
        return true
    }
}

internal fun nearerCameraHlsStart(durationMs: Long, defaultPositionMs: Long, currentPositionMs: Long): Long? {
    if (durationMs <= playlistHeadroomMillis || defaultPositionMs < 0L || currentPositionMs < 0L) return null
    val nearLive = durationMs - playlistHeadroomMillis
    return nearLive.takeIf { it - maxOf(defaultPositionMs, currentPositionMs) >= startupSeekThresholdMillis }
}

@androidx.annotation.OptIn(UnstableApi::class)
private fun createCameraPlayer(context: Context, stream: HttpUrl, transport: OkHttpClient): ExoPlayer {
    val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
    if (Build.DEVICE.equals("TB128FU", ignoreCase = true)) {
        // This Lenovo decoder can stall on HEVC streams above its advertised level.
        renderers.forceDisableMediaCodecAsynchronousQueueing()
        renderers.setMediaCodecSelector { mimeType, secure, tunneling ->
            val decoders = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
            if (mimeType == MimeTypes.VIDEO_H265) decoders.sortedBy { !it.softwareOnly } else decoders
        }
    }
    val buffer = DefaultLoadControl.Builder().setBufferDurationsMs(10_000, 20_000, 500, 1_500).build()
    val item = MediaItem.Builder().setUri(stream.toString())
        .setLiveConfiguration(MediaItem.LiveConfiguration.Builder()
            .setTargetOffsetMs(cameraLiveOffsetMillis)
            .build())
        .build()
    val source = HlsMediaSource.Factory(OkHttpDataSource.Factory(transport))
        .createMediaSource(item)
    return ExoPlayer.Builder(context, renderers).setLoadControl(buffer).build().apply {
        setMediaSource(source)
    }
}
