package com.hernan.mtgscanner.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.roundToInt

/** Una foto de página en Android: Bitmap derecho y ML Kit para el OCR. */
class AndroidPagePhoto(private val bitmap: Bitmap) : PagePhoto {
    override val width get() = bitmap.width
    override val height get() = bitmap.height

    override fun rgb(x: Int, y: Int): Int =
        bitmap.getPixel(x.coerceIn(0, bitmap.width - 1), y.coerceIn(0, bitmap.height - 1)) and 0xFFFFFF

    override suspend fun ocr(region: GuideRegion.Rect?): List<OcrLine> {
        val (img, dx, dy) = if (region == null) Triple(bitmap, 0, 0) else crop(region)
        val text = suspendCancellableCoroutine { cont ->
            client.process(InputImage.fromBitmap(img, 0))
                .addOnSuccessListener { cont.resume(it) }
                .addOnFailureListener { cont.resumeWithException(it) }
        }
        if (img !== bitmap) img.recycle()
        return text.textBlocks.flatMap { it.lines }.mapNotNull { l ->
            l.boundingBox?.let { OcrLine(l.text, it.left + dx, it.top + dy, it.right + dx, it.bottom + dy, l.angle) }
        }
    }

    override fun jpeg(region: GuideRegion.Rect, maxSide: Int): ByteArray {
        val (img, _, _) = crop(region)
        val k = minOf(1f, maxSide.toFloat() / max(img.width, img.height))
        val scaled = if (k < 1f) Bitmap.createScaledBitmap(img, (img.width * k).roundToInt(), (img.height * k).roundToInt(), true) else img
        val out = java.io.ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
        if (scaled !== img) scaled.recycle()
        if (img !== bitmap) img.recycle()
        return out.toByteArray()
    }

    private fun crop(r: GuideRegion.Rect): Triple<Bitmap, Int, Int> {
        val x0 = r.left.toInt().coerceIn(0, bitmap.width - 1)
        val y0 = r.top.toInt().coerceIn(0, bitmap.height - 1)
        val x1 = r.right.toInt().coerceIn(x0 + 1, bitmap.width)
        val y1 = r.bottom.toInt().coerceIn(y0 + 1, bitmap.height)
        return Triple(Bitmap.createBitmap(bitmap, x0, y0, x1 - x0, y1 - y0), x0, y0)
    }

    companion object {
        private val client by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

        /**
         * Lee una foto (de la cámara o la galería), la endereza según su EXIF y la reduce a
         * [maxSide]. null si no se puede leer.
         */
        fun load(context: Context, uri: Uri, maxSide: Int): AndroidPagePhoto? {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            // Solo lee el tamaño (decodeStream devuelve null en este modo).
            (resolver.openInputStream(uri) ?: return null).use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return null
            val rotation = resolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
            val k = minOf(1f, maxSide.toFloat() / max(decoded.width, decoded.height))
            val m = Matrix().apply { postScale(k, k); postRotate(rotation) }
            val upright = if (k < 1f || rotation != 0f) Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true) else decoded
            if (upright !== decoded) decoded.recycle()
            return AndroidPagePhoto(upright)
        }
    }
}
