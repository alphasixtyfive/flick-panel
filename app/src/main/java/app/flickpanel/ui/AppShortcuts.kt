package app.flickpanel.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import app.flickpanel.config.TileKind
import app.flickpanel.config.TileSpec
import app.flickpanel.panelTaskMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class LauncherApp(val packageName: String, val label: String)

@Composable
internal fun rememberOpenWebLink(): (String) -> Unit {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    return remember(handler, context) {
        { link ->
            val restriction = context.panelTaskMode.restriction("open the link")
            if (restriction != null) {
                Toast.makeText(context, restriction, Toast.LENGTH_SHORT).show()
            } else {
                try {
                    handler.openUri(link)
                } catch (_: SecurityException) {
                    Toast.makeText(context, "Android blocked this link", Toast.LENGTH_SHORT).show()
                } catch (_: IllegalArgumentException) {
                    Toast.makeText(context, "No browser available", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}

@Composable
internal fun AppPicker(added: Set<String>, onInput: () -> Unit, choose: (TileSpec) -> Unit) {
    val context = LocalContext.current
    var apps by remember(context.packageName) { mutableStateOf<List<LauncherApp>?>(null) }
    LaunchedEffect(context.packageName) {
        apps = withContext(Dispatchers.IO) {
            val manager = context.packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            manager.queryIntentActivities(launcher, 0).mapNotNull {
                val pkg = it.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                val label = try { it.loadLabel(manager)?.toString() } catch (_: RuntimeException) { null }
                LauncherApp(pkg, label?.takeIf(String::isNotBlank) ?: pkg)
            }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
        }
    }
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(horizontal = setupPadding, vertical = 9.dp)) {
        SetupSearchField(query, {
            query = it
            onInput()
        }, "Search apps", Modifier.fillMaxWidth())
        val available = apps
        if (available == null) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(15.dp))
            return@Column
        }
        val results = remember(available, added, query) {
            val search = query.trim()
            available.filter { it.packageName !in added && it.label.contains(search, ignoreCase = true) }
        }
        if (results.isEmpty()) Text("No matching apps", Modifier.padding(vertical = 14.dp))
        LazyColumn(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            items(results, key = { it.packageName }) { app ->
                ListItem(
                    headlineContent = { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingContent = { Icon(Icons.Rounded.Apps, null, tint = MaterialTheme.colorScheme.primary) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button) {
                        choose(TileSpec("app:${app.packageName}", TileKind.APP, app.label.take(72)))
                    },
                )
            }
        }
    }
}

@Composable
internal fun AppTile(tile: TileSpec, modifier: Modifier, open: (String) -> Unit) {
    val context = LocalContext.current
    val pkg = tile.appPackage ?: return
    val label = tile.label ?: pkg.substringAfterLast('.')
    var icon by remember(pkg) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(pkg) {
        icon = withContext(Dispatchers.IO) {
            try { context.packageManager.getApplicationIcon(pkg).toBitmap(72, 72) }
            catch (_: PackageManager.NameNotFoundException) { null }
            // A package can disappear or lose its drawable while the dashboard is being built.
            catch (_: RuntimeException) { null }
        }
    }
    val image = remember(icon) { icon?.asImageBitmap() }
    val colors = MaterialTheme.colorScheme
    val locked = tile.requiresAppPin
    Surface(onClick = { open(pkg) }, modifier = modifier, shape = panelCardShape, color = colors.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = tileContentPadding, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (image != null) Image(image, null, Modifier.size(tileIconSize))
            else TileIconBadge(Icons.Rounded.Apps, colors.surfaceContainer, colors.primary)
            TileTitle(label, Modifier.weight(1f))
            Icon(if (locked) Icons.Rounded.Lock else Icons.Rounded.ArrowOutward,
                if (locked) "Setup PIN required" else "Open app", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        }
    }
}
