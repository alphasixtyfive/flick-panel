package app.flickpanel.ui

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.flickpanel.BuildConfig
import app.flickpanel.ha.readImage
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Cache
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal fun interface MapTiles {
    suspend fun load(id: TileId): ImageBitmap?
}

// The map client never inherits the Home Assistant session or credentials.
internal fun osmRequest(id: TileId): Request {
    require(id.zoom in 0..19 && id.x in 0 until (1 shl id.zoom) && id.y in 0 until (1 shl id.zoom))
    return Request.Builder()
        .url("https://tile.openstreetmap.org/${id.zoom}/${id.x}/${id.y}.png")
        .header("User-Agent", "FlickPanel/${BuildConfig.VERSION_NAME} (+https://github.com/alphasixtyfive/flick-panel)")
        .build()
}

internal class OsmTiles(private val client: OkHttpClient) : MapTiles {
    override suspend fun load(id: TileId): ImageBitmap? = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(osmRequest(id))
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resume(null)
            override fun onResponse(call: Call, response: Response) {
                val bitmap = try {
                    response.use { decodeTile(it) }
                } catch (_: IOException) {
                    null
                }
                continuation.resume(bitmap)
            }
        })
    }

    private fun decodeTile(response: Response): ImageBitmap? {
        if (response.body?.contentType()?.subtype != "png") return null
        val bytes = response.readImage(512 * 1024L) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth != 256 || bounds.outHeight != 256) return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }

    companion object {
        private var shared: OsmTiles? = null

        @Synchronized
        fun get(cacheDir: File): OsmTiles = shared ?: OsmTiles(
            OkHttpClient.Builder()
                .cache(Cache(File(cacheDir, "osm"), 32L * 1024 * 1024))
                .dispatcher(Dispatcher().apply { maxRequestsPerHost = 3 })
                .connectTimeout(5, TimeUnit.SECONDS)
                .callTimeout(18, TimeUnit.SECONDS)
                .followRedirects(false)
                .build()
        ).also { shared = it }
    }
}
