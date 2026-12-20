package com.hernan.mtgscanner.scan

/**
 * Una foto con varias cartas (una página de carpeta), ya derecha y a buena resolución. Cada
 * plataforma la lee con su OCR; sus píxeles sirven de [ArtSampler] (ilustración, borde y símbolo).
 */
interface PagePhoto : ArtSampler {
    val width: Int
    val height: Int

    /** Líneas del OCR de toda la foto o de una zona, en coordenadas de la foto. */
    suspend fun ocr(region: GuideRegion.Rect? = null): List<OcrLine>

    /** JPEG de una zona (la miniatura de una carta), con el lado mayor de como mucho [maxSide]. */
    fun jpeg(region: GuideRegion.Rect, maxSide: Int = 640): ByteArray
}

/** Una carta de la página: su sitio en la rejilla, su zona en la foto y lo reconocido (o null). */
class PageCard(val row: Int, val col: Int, /** La carta entera, para su miniatura. */ val region: GuideRegion.Rect, val result: FrameResult?)

/**
 * Reconoce todas las cartas de una foto de página: OCR de la foto entera, reparto del texto por
 * carta ([BinderPage]) y reconocimiento de cada una. Las que no salen exactas se vuelven a leer
 * recortadas: en la foto entera la letra pequeña (número de coleccionista) se lee peor.
 * [FrameRecognizer] no es para varios hilos: llamar de una en una.
 */
suspend fun readPage(photo: PagePhoto, recognizer: FrameRecognizer, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): List<PageCard> {
    val cells = BinderPage.split(photo.ocr())
    return cells.mapIndexed { i, cell ->
        onProgress(i, cells.size)
        val region = cardRegion(cell.lines, photo)
        var result = recognizer.recognize(cell.lines, photo)
        if (result == null || !result.exact) {
            // Solo el texto de la carta, con poco margen: más ancho entraría el de las vecinas.
            val text = textRegion(cell.lines, photo)
            val again = photo.ocr(text).filter { text.contains((it.left + it.right) / 2f, (it.top + it.bottom) / 2f) }
            val second = recognizer.recognize(again, photo)
            if (second != null && (result == null || (second.exact && !result.exact))) result = second
        }
        PageCard(cell.row, cell.col, region, result)
    }.also { onProgress(cells.size, cells.size) }
}

/** Lo que ocupa el texto de la carta en la foto (del nombre al pie), con un poco de margen. */
private fun textRegion(lines: List<OcrLine>, photo: PagePhoto): GuideRegion.Rect {
    val l = lines.minOf { it.left }
    val t = lines.minOf { it.top }
    val r = lines.maxOf { it.right }
    val b = lines.maxOf { it.bottom }
    val mx = (r - l) * 0.06f
    val my = (b - t) * 0.04f
    return GuideRegion.Rect(
        (l - mx).coerceAtLeast(0f), (t - my).coerceAtLeast(0f),
        (r + mx).coerceAtMost(photo.width.toFloat()), (b + my).coerceAtMost(photo.height.toFloat()),
    )
}

/** La carta entera en la foto, para su miniatura: el texto más el marco, en proporción 63×88. */
private fun cardRegion(lines: List<OcrLine>, photo: PagePhoto): GuideRegion.Rect {
    val l = lines.minOf { it.left }
    val t = lines.minOf { it.top }
    val r = lines.maxOf { it.right }
    val b = lines.maxOf { it.bottom }
    // El texto va del nombre al pie: se añade el marco y se lleva a la proporción de la carta
    // (63×88), para que la miniatura recortada no corte el nombre.
    var w = (r - l) * 1.12f
    var h = (b - t) * 1.08f
    if (w / h < 63f / 88f) w = h * 63f / 88f else h = w * 88f / 63f
    val cx = (l + r) / 2f
    val cy = (t + b) / 2f
    return GuideRegion.Rect(
        (cx - w / 2).coerceAtLeast(0f), (cy - h / 2).coerceAtLeast(0f),
        (cx + w / 2).coerceAtMost(photo.width.toFloat()), (cy + h / 2).coerceAtMost(photo.height.toFloat()),
    )
}
