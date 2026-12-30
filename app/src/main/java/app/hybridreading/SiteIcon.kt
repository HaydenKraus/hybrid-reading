package app.hybridreading

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/** Only icons supplied by WebView. Never contact an external favicon provider. */
internal object SiteIcons {
    private val icons = mutableStateMapOf<String, Bitmap>()
    private val writer = Executors.newSingleThreadExecutor()

    private fun file(
        context: Context,
        host: String,
    ): File {
        val key = MessageDigest.getInstance("SHA-256").digest(host.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(context.cacheDir, "favicon-$key.png")
    }

    fun save(
        context: Context,
        url: String?,
        icon: Bitmap?,
    ) {
        val host = UrlTools.host(url.orEmpty()) ?: return
        if (icon == null || icon.isRecycled) return
        val bitmap = if (icon.width > 96 || icon.height > 96) icon.scale(96, 96) else icon
        val existing = icons[host]
        if (existing != null && (existing === bitmap || existing.sameAs(bitmap))) return
        if (icons.size >= 64 && host !in icons) icons.remove(icons.keys.first())
        icons[host] = bitmap
        if (SitesStore.sites.value.none { UrlTools.host(it.url) == host }) return
        val app = context.applicationContext
        writer.execute {
            runCatching {
                file(app, host).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    fun clear(
        context: Context,
        url: String,
    ) {
        val host = UrlTools.host(url) ?: return
        icons.remove(host)
        val app = context.applicationContext
        writer.execute { file(app, host).delete() }
    }

    @Composable
    fun icon(host: String): Bitmap? {
        icons[host]?.let { return it }
        val context = LocalContext.current.applicationContext
        val cached by produceState<Bitmap?>(null, host) {
            val decoded =
                withContext(Dispatchers.IO) {
                    val path = file(context, host)
                    if (path.isFile) BitmapFactory.decodeFile(path.path) else null
                }
            if (decoded != null && icons[host] == null) {
                if (icons.size >= 64) icons.remove(icons.keys.first())
                icons[host] = decoded
            }
            value = decoded
        }
        return cached
    }
}

@Composable
internal fun SiteIcon(site: Site) {
    val host = remember(site.url) { UrlTools.host(site.url) ?: site.id }
    val bitmap = SiteIcons.icon(host)
    Box(
        modifier =
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap == null) {
            Text(
                text = site.title.trim().ifBlank { host }.take(1).uppercase(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        } else {
            Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.size(24.dp))
        }
    }
}
