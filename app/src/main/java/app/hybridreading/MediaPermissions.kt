package app.hybridreading

import android.Manifest
import android.view.View
import android.webkit.PermissionRequest
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.URI

internal fun httpsOrigin(url: String?): String? {
    val uri = runCatching { URI(url ?: return null) }.getOrNull() ?: return null
    if (!uri.scheme.equals("https", true) || uri.rawUserInfo != null) return null
    val host = uri.host?.lowercase() ?: return null
    return when (uri.port) {
        -1, 443 -> "https://$host"
        in 1..65535 -> "https://$host:${uri.port}"
        else -> null
    }
}

internal fun sameHttpsOrigin(
    first: String?,
    second: String?,
): Boolean = httpsOrigin(first)?.let { it == httpsOrigin(second) } == true

internal class MediaPermissions {
    private var active: WebView? = null
    private var pending by mutableStateOf<PermissionRequest?>(null)
    private var awaitingSystem by mutableStateOf(false)

    val prompt: PermissionRequest? get() = pending.takeUnless { awaitingSystem }

    fun activate(view: WebView?) {
        if (active !== view) {
            reset()
            active = view
        }
    }

    private fun matches(request: PermissionRequest): Boolean {
        val view = active ?: return false
        return view.isShown && view.windowVisibility == View.VISIBLE &&
            sameHttpsOrigin(view.url, request.origin?.toString())
    }

    fun request(
        owner: WebView,
        request: PermissionRequest,
    ) {
        if (owner !== active || pending != null || awaitingSystem ||
            requiredPermissions(request).isEmpty() || !matches(request)
        ) {
            request.deny()
            return
        }
        pending = request
    }

    fun cancel(request: PermissionRequest) {
        if (pending === request) pending = null
    }

    fun invalidate(view: WebView) {
        if (active === view) reset()
    }

    fun reset() {
        val request = pending
        pending = null
        // Старый системный ответ не должен попасть в новый запрос.
        request?.deny()
    }

    fun deny(request: PermissionRequest) {
        if (prompt === request) reset()
    }

    fun approve(
        request: PermissionRequest,
        launch: (Array<String>) -> Unit,
    ) {
        if (prompt !== request) return
        if (!matches(request)) return reset()
        if (allGranted(active!!.context, request)) {
            pending = null
            grantSupported(request)
            return
        }
        awaitingSystem = true
        runCatching { launch(requiredPermissions(request).toTypedArray()) }
            .onFailure { systemResult(emptyMap()) }
    }

    fun systemResult(result: Map<String, Boolean>) {
        if (!awaitingSystem) return
        awaitingSystem = false
        val request = pending ?: return
        pending = null
        if (matches(request) && requiredPermissions(request).all { result[it] == true } &&
            allGranted(active!!.context, request)
        ) {
            grantSupported(request)
        } else {
            request.deny()
        }
    }
}

@Composable
internal fun MediaPermissionDialog(media: MediaPermissions) {
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            media.systemResult(it)
        }
    val request = media.prompt ?: return
    val devices =
        requiredPermissions(request).joinToString(" и ") {
            if (it == Manifest.permission.CAMERA) "камере" else "микрофону"
        }
    AlertDialog(
        onDismissRequest = { media.deny(request) },
        title = { Text("Доступ к $devices") },
        text = { Text("Разрешить сайту ${httpsOrigin(request.origin.toString())} доступ к $devices?") },
        confirmButton = {
            TextButton(onClick = { media.approve(request) { launcher.launch(it) } }) { Text("Разрешить") }
        },
        dismissButton = {
            TextButton(onClick = { media.deny(request) }) { Text("Запретить") }
        },
    )
}
