package com.hernan.mtgscanner.data

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.hernan.mtgscanner.ui.PlatformFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Ficheros elegidos por el usuario (Storage Access Framework) y el menú de compartir.
 * Los ficheros para compartir se escriben en la caché (cache/exports, ver file_paths.xml).
 */
class AndroidFiles(private val context: Context) : PlatformFiles {

    override suspend fun read(uri: String, maxBytes: Int): ByteArray = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(Uri.parse(uri))!!.use { input ->
            val data = input.readBytes()
            require(data.size <= maxBytes) { "> ${maxBytes / 1_048_576} MB" }
            data
        }
    }

    override fun displayName(uri: String): String? = runCatching {
        context.contentResolver.query(Uri.parse(uri), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    override suspend fun write(uri: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(Uri.parse(uri), "wt")!!.use { it.write(bytes) }
    }

    override fun shareText(text: String, subject: String, title: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, text)
        start(Intent.createChooser(send, title))
    }

    override fun sharePath(path: String, mime: String, subject: String?, title: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", File(path))
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        subject?.let { send.putExtra(Intent.EXTRA_SUBJECT, it) }
        start(Intent.createChooser(send, title))
    }

    override fun email(to: String, subject: String, body: String, attachment: String?, title: String) {
        fun Intent.message() = putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
            .putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, body)
        val send = Intent(Intent.ACTION_SEND).setType(if (attachment == null) "text/plain" else "image/jpeg").message()
        if (attachment == null) {
            // Un mailto: solo lo abren las apps de correo. Sin ninguna, el menú de compartir.
            try {
                start(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$to")).message())
            } catch (_: ActivityNotFoundException) {
                start(Intent.createChooser(send, title))
            }
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", File(attachment))
        send.putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri("", uri)
        // Con foto no vale mailto (no lleva adjuntos) y desde targetSdk 36 tampoco el truco del
        // selector: si hay una sola app de correo se abre directamente; si no, el menú de compartir.
        val pm = context.packageManager
        val mailApps = pm.queryIntentActivities(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")), 0)
            .map { it.activityInfo.packageName }.distinct()
        val mailApp = mailApps.singleOrNull()?.takeIf { Intent(send).setPackage(it).resolveActivity(pm) != null }
        start(if (mailApp != null) send.setPackage(mailApp) else Intent.createChooser(send, title))
    }

    override val appInfo: String
        get() {
            val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
            return "MTG Scanner ${pkg.versionName} (${PackageInfoCompat.getLongVersionCode(pkg)}) · " +
                "Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}"
        }

    override fun exportPath(name: String): String = exportFile(name).path

    /** Un fichero nuevo en cache/exports (borra los de otras veces con la misma extensión). */
    fun exportFile(name: String): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val ext = name.substringAfterLast('.', "")
        dir.listFiles { f -> f.name.endsWith(".$ext") }?.forEach { it.delete() }
        return File(dir, name)
    }

    /** Desde fuera de una actividad (el contexto de la app) hace falta una tarea nueva. */
    private fun start(intent: Intent) = context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
