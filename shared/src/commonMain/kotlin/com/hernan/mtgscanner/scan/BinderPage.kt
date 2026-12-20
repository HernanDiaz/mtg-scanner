package com.hernan.mtgscanner.scan

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Reparte el texto de una foto de varias cartas en rejilla (una página de carpeta, 3×3)
 * entre las cartas, para reconocer cada una por separado con [FrameRecognizer].
 *
 *  - Columnas: el texto de una carta ocupa casi todo su ancho y entre cartas hay un hueco
 *    sin texto (márgenes + bolsillo de la funda): se juntan los tramos horizontales del texto.
 *  - Filas: no se pueden sacar igual, porque la ilustración deja un hueco sin texto más
 *    grande que el que hay entre cartas. Se usa el paso entre columnas por la proporción de
 *    la carta y se coloca la rejilla justo encima de los nombres de la primera fila,
 *    ajustándola para que los cortes no atraviesen líneas.
 */
object BinderPage {

    /**
     * Una carta de la página: sus líneas (tal como las dio el OCR) y su recuadro en la página
     * enderezada, es decir, girando la imagen [angle] grados en contra de su inclinación.
     */
    data class Cell(val row: Int, val col: Int, val bounds: GuideRegion.Rect, val lines: List<OcrLine>, val angle: Float = 0f)

    /** Paso vertical / horizontal entre cartas: (88 + 4) / (63 + 4) mm con bolsillos de ~4 mm. */
    private const val PITCH_RATIO = 92f / 67f

    /**
     * Si la foto está algo torcida, las columnas se solapan y los cortes entre filas
     * atraviesan líneas: primero se endereza el texto con la inclinación mediana de las líneas.
     */
    fun split(lines: List<OcrLine>): List<Cell> {
        val usable = lines.filter { it.right > it.left && it.bottom > it.top }
        val angles = usable.filter { abs(it.angle) < 20f && it.text.length >= 4 }.map { it.angle }.sorted()
        val angle = if (angles.isEmpty()) 0f else angles[angles.size / 2]
        if (abs(angle) < 0.5f) return splitStraight(usable)
        val straight = usable.map { deskew(it, angle) }
        return splitStraight(straight).map { cell ->
            cell.copy(lines = cell.lines.map { l -> usable[straight.indexOfFirst { it === l }] }, angle = angle)
        }
    }

    /** La caja de la línea en la imagen girada [angle] grados al revés (alrededor del origen). */
    private fun deskew(line: OcrLine, angle: Float): OcrLine {
        val own = if (abs(line.angle) < 20f) line.angle else angle
        // La caja del OCR rodea la línea inclinada: su alto incluye parte del ancho.
        val c = cos(abs(own) * PI / 180).toFloat()
        val s = sin(abs(own) * PI / 180).toFloat()
        val bw = (line.right - line.left).toFloat()
        val bh = (line.bottom - line.top).toFloat()
        val d = c * c - s * s
        val w = ((bw * c - bh * s) / d).coerceAtLeast(bw * 0.5f)
        val h = ((bh * c - bw * s) / d).coerceIn(bh * 0.2f, bh)
        val a = angle * PI / 180
        val cx = (line.left + line.right) / 2f
        val cy = (line.top + line.bottom) / 2f
        val x = (cx * cos(a) + cy * sin(a)).toFloat()
        val y = (-cx * sin(a) + cy * cos(a)).toFloat()
        return OcrLine(line.text, (x - w / 2).toInt(), (y - h / 2).toInt(), (x + w / 2).toInt(), (y + h / 2).toInt())
    }

    private fun splitStraight(usable: List<OcrLine>): List<Cell> {
        if (usable.isEmpty()) return emptyList()
        val columns = columns(usable)
        if (columns.isEmpty()) return emptyList()

        // Paso horizontal: entre centros de columnas vecinas, sabiendo que el texto ocupa casi
        // todo el ancho de la carta (si falta una columna entera, el hueco vale por dos pasos).
        val centers = columns.map { (it.first + it.second) / 2f }
        val widths = columns.map { it.second - it.first }.sorted()
        val widthPitch = widths[widths.size / 2] / 0.88f * (67f / 63f)
        val steps = centers.zipWithNext { a, b -> b - a }
        val skips = steps.map { (it / widthPitch).roundToInt().coerceAtLeast(1) }
        val px = if (steps.isEmpty()) widthPitch else steps.zip(skips) { s, n -> s / n }.average().toFloat()
        val colIndex = listOf(0) + skips.runningReduce(Int::plus)
        val bounds = columnBounds(columns, px)

        val (y0, py) = rowGrid(usable, px * PITCH_RATIO)
        val maxBottom = usable.maxOf { it.bottom }
        val rows = ceil((maxBottom - y0) / py).toInt().coerceAtLeast(1)

        val cells = mutableListOf<Cell>()
        for (c in columns.indices) for (r in 0 until rows) {
            val top = y0 + r * py
            val rect = GuideRegion.Rect(bounds[c].first, top, bounds[c].second, top + py)
            val inside = usable.filter { rect.contains((it.left + it.right) / 2f, (it.top + it.bottom) / 2f) }
            if (inside.isNotEmpty()) cells += Cell(r, colIndex[c], rect, inside)
        }
        return cells.sortedWith(compareBy({ it.row }, { it.col }))
    }

    /** Tramos horizontales [inicio, fin] cubiertos por texto, de izquierda a derecha. */
    private fun columns(lines: List<OcrLine>): List<Pair<Float, Float>> {
        val spans = lines.map { it.left.toFloat() to it.right.toFloat() }.sortedBy { it.first }
        val merged = mutableListOf<Pair<Float, Float>>()
        for (s in spans) {
            val last = merged.lastOrNull()
            if (last != null && s.first <= last.second) merged[merged.size - 1] = last.first to maxOf(last.second, s.second)
            else merged += s
        }
        // Un tramo estrecho suelto (un "1/1", el símbolo de maná) es parte de la columna más cercana.
        val widest = merged.maxOf { it.second - it.first }
        val result = merged.toMutableList()
        while (result.size > 1) {
            val i = result.indices.minByOrNull { result[it].second - result[it].first }!!
            if (result[i].second - result[i].first >= widest * 0.4f) break
            val left = if (i > 0) result[i].first - result[i - 1].second else Float.MAX_VALUE
            val right = if (i < result.size - 1) result[i + 1].first - result[i].second else Float.MAX_VALUE
            val j = if (left <= right) i - 1 else i + 1
            val a = minOf(i, j)
            result[a] = minOf(result[a].first, result[a + 1].first) to maxOf(result[a].second, result[a + 1].second)
            result.removeAt(a + 1)
        }
        return result
    }

    /** Los límites de cada columna: a mitad del hueco con la vecina, o medio paso hacia fuera. */
    private fun columnBounds(columns: List<Pair<Float, Float>>, px: Float): List<Pair<Float, Float>> =
        columns.indices.map { i ->
            val c = (columns[i].first + columns[i].second) / 2f
            val left = if (i > 0) (columns[i - 1].second + columns[i].first) / 2f else c - px / 2f
            val right = if (i < columns.size - 1) (columns[i].second + columns[i + 1].first) / 2f else c + px / 2f
            left to right
        }

    /**
     * La primera fila empieza justo encima de la línea más alta (el nombre de una carta de
     * la primera fila). Se prueban pequeños ajustes del inicio y del paso y se queda el que
     * menos líneas corta; a igualdad, el más cercano a lo esperado.
     */
    private fun rowGrid(lines: List<OcrLine>, expectedPitch: Float): Pair<Float, Float> {
        val top = lines.minOf { it.top }.toFloat()
        val maxBottom = lines.maxOf { it.bottom }.toFloat()
        val lineH = lines.map { it.bottom - it.top }.sorted()[lines.size / 2].toFloat()
        var best = (top - lineH) to expectedPitch
        var bestCost = Float.MAX_VALUE
        for (ps in -8..8) {
            val py = expectedPitch * (1 + ps * 0.01f)
            for (os in 0..20) {
                val y0 = top - lineH * 0.3f - os * py * 0.01f
                val rows = ceil((maxBottom - y0) / py).toInt()
                val cuts = (1 until rows).map { y0 + it * py }
                val crossed = lines.count { l -> cuts.any { it > l.top && it < l.bottom } }
                // Desempate: lo más cercano al paso esperado y a la línea más alta.
                val cost = crossed + abs(ps) * 0.01f + os * 0.005f
                if (cost < bestCost) { bestCost = cost; best = y0 to py }
            }
        }
        return best
    }
}
