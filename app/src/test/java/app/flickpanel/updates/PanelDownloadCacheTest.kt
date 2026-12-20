package app.flickpanel.updates

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PanelDownloadCacheTest {
    @get:Rule val cache = TemporaryFolder()

    @Test fun sameSizeCorruptionAndInterruptedDownloadsAreNeverOfferedForInstall() = runBlocking {
        val download = PanelUpdateDownload(cache.root)
        val digest = MessageDigest.getInstance("SHA-256").apply { update("good".toByteArray()) }.hexDigest()
        val release = PanelRelease("1.2.3", "https://example.invalid", 4L, digest)
        val file = File(cache.newFolder("panel-updates"), "$digest.apk")
        for (bad in listOf("ba", "oops")) {
            file.writeText(bad)
            assertNull(download.cached(release))
            assertFalse(file.exists())
        }
        file.writeText("good")
        assertEquals(file, download.cached(release))
    }
}
