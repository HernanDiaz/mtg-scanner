package com.hernan.mtgscanner.scan

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGImageCreateWithImageInRect
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIImage

/**
 * Una foto de página en iPhone: la imagen derecha ([PreparedImage]) y Vision para el OCR.
 * [keep] es la UIImage que mantiene viva la imagen mientras se usa la foto.
 */
class IosPagePhoto(private val image: PreparedImage, @Suppress("unused") private val keep: UIImage) : PagePhoto {
    override val width get() = image.width
    override val height get() = image.height

    override fun rgb(x: Int, y: Int): Int = image.rgb(x, y)

    override suspend fun ocr(region: GuideRegion.Rect?): List<OcrLine> = withContext(Dispatchers.Default) {
        if (region == null) return@withContext recognizeText(image.cgImage, width, height)
        val (x0, y0, w, h) = clamp(region)
        val crop = CGImageCreateWithImageInRect(image.cgImage, CGRectMake(x0.toDouble(), y0.toDouble(), w.toDouble(), h.toDouble()))
            ?: return@withContext emptyList()
        try {
            recognizeText(crop, w, h).map { it.copy(left = it.left + x0, top = it.top + y0, right = it.right + x0, bottom = it.bottom + y0) }
        } finally {
            CGImageRelease(crop)
        }
    }

    override fun jpeg(region: GuideRegion.Rect, maxSide: Int): ByteArray {
        val (x0, y0, w, h) = clamp(region)
        val crop = CGImageCreateWithImageInRect(image.cgImage, CGRectMake(x0.toDouble(), y0.toDouble(), w.toDouble(), h.toDouble()))
            ?: return ByteArray(0)
        // CgFrame retiene la imagen: se suelta la referencia propia.
        val bytes = CgFrame(crop, w, h).jpeg(maxSide, 85)
        CGImageRelease(crop)
        return bytes
    }

    private data class Box(val x: Int, val y: Int, val w: Int, val h: Int)

    private fun clamp(r: GuideRegion.Rect): Box {
        val x0 = r.left.toInt().coerceIn(0, width - 1)
        val y0 = r.top.toInt().coerceIn(0, height - 1)
        val x1 = r.right.toInt().coerceIn(x0 + 1, width)
        val y1 = r.bottom.toInt().coerceIn(y0 + 1, height)
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    companion object {
        /** Una foto de la cámara o la fototeca, derecha y reducida a [maxSide]. */
        fun from(image: UIImage, maxSide: Int): IosPagePhoto {
            val (prepared, upright) = PreparedImage.from(image, maxSide)
            return IosPagePhoto(prepared, upright)
        }
    }
}
