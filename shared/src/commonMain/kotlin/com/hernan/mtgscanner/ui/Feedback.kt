package com.hernan.mtgscanner.ui

import com.hernan.mtgscanner.data.CardPrinting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import org.jetbrains.compose.resources.getString

/** Adonde llegan los informes de cartas mal reconocidas y las sugerencias (el correo de HDRS). */
const val FEEDBACK_EMAIL = "hdr.suggestion@gmail.com"

/**
 * Informar de una carta mal reconocida: un correo con lo que leyó la app y la foto del
 * escaneo ([photoJpeg]), si la hay. Con esas fotos se miden los fallos y se ajusta el
 * reconocimiento. Solo se abre la app de correo: el usuario decide si lo envía.
 */
suspend fun reportWrongCard(files: PlatformFiles, printing: CardPrinting, lang: String, doubtful: Boolean, photoJpeg: ByteArray?) {
    val attachment = photoJpeg?.let { bytes ->
        files.exportPath("mtg-scanner-scan.jpg").also { path ->
            withContext(Dispatchers.IO) { FileSystem.SYSTEM.write(path.toPath()) { write(bytes) } }
        }
    }
    val body = buildString {
        append(getString(Res.string.report_body))
        if (attachment == null) append("\n\n").append(getString(Res.string.report_no_photo))
        // Lo técnico, en inglés y sin traducir: es para quien lo recibe.
        append("\n\n\n---\nRecognised: ${printing.name} · ${printing.setCode.uppercase()} #${printing.collectorNumber}")
        append(" · ${lang.uppercase()}${if (doubtful) " · doubtful edition" else ""}")
        append("\nCard id: ${printing.id}\n${files.appInfo}")
    }
    files.email(FEEDBACK_EMAIL, getString(Res.string.report_subject, printing.name), body, attachment,
        getString(Res.string.send_by_email))
}

/** Sugerencias y quejas: un correo en blanco con la versión de la app y del móvil. */
suspend fun emailFeedback(files: PlatformFiles) {
    val body = "${getString(Res.string.feedback_body)}\n\n\n---\n${files.appInfo}"
    files.email(FEEDBACK_EMAIL, getString(Res.string.feedback_subject), body, null, getString(Res.string.send_by_email))
}

/** La foto más reciente de [paths] (fotos de las copias, ver CardPhotos), o null. */
suspend fun newestPhoto(paths: List<String>): ByteArray? = withContext(Dispatchers.IO) {
    paths.firstOrNull()?.let { runCatching { FileSystem.SYSTEM.read(it.toPath()) { readByteArray() } }.getOrNull() }
}
