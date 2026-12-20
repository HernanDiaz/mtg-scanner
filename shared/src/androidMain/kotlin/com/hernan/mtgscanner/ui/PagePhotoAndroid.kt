package com.hernan.mtgscanner.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.hernan.mtgscanner.scan.AndroidPagePhoto
import com.hernan.mtgscanner.scan.PagePhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * La cámara del sistema (foto a resolución completa, no un fotograma del escáner) o el selector
 * de fotos, que no pide permisos. La foto de la cámara se guarda en la caché (cache/exports, la
 * carpeta que la app comparte con FileProvider) y se sobrescribe en cada página.
 */
@Composable
actual fun rememberPagePhotoSource(onPhoto: (PagePhoto?) -> Unit): PagePhotoSource {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val deliver by rememberUpdatedState(onPhoto)
    val shotUri = remember {
        val file = File(File(context.cacheDir, "exports").apply { mkdirs() }, "binder_page.jpg")
        FileProvider.getUriForFile(context, context.packageName + ".files", file)
    }
    fun load(uri: Uri) {
        scope.launch {
            val photo = withContext(Dispatchers.IO) { runCatching { AndroidPagePhoto.load(context, uri, PAGE_MAX_SIDE) }
                .onFailure { android.util.Log.w("Binder", "No se pudo leer la foto $uri", it) }.getOrNull() }
            deliver(photo)
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) load(shotUri) else deliver(null) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) load(uri) else deliver(null) }
    return remember {
        PagePhotoSource(
            takePhoto = { runCatching { camera.launch(shotUri) } },
            pickPhoto = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        )
    }
}
