package com.hernan.mtgscanner

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.hernan.mtgscanner.scan.ArtSampler
import com.hernan.mtgscanner.scan.BinderPage
import com.hernan.mtgscanner.scan.FrameRecognizer
import com.hernan.mtgscanner.scan.OcrLine
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Páginas de carpeta (varias cartas por foto): OCR de la foto entera, reparto del texto
 * por carta con [BinderPage] y reconocimiento de cada una. Informe en files/binder_<subconjunto>.tsv.
 *   -e subset binder -e maxside 4000
 */
@RunWith(AndroidJUnit4::class)
class BinderEval {

    @Test fun evaluate() {
        val args = InstrumentationRegistry.getArguments()
        val subset = args.getString("subset")
        assumeTrue("Falta -e subset <nombre>", subset != null)
        val maxSide = args.getString("maxside", "4000").toInt()
        val recrop = args.getString("recrop", "true").toBoolean()
        val filesDir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)!!
        val dir = File(filesDir, "testset/$subset")
        val catalog = appCatalog()
        val recognizer = FrameRecognizer(catalog.names, catalog.setCodes, catalog::printingsOf, catalog::bySetAndNumber, catalog::art,
            catalog.symbols, catalog::nameLanguages, catalog::setLanguages, catalog::searchArt)
        val ocr = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

        val csv = String(shellBytes(File(dir, "labels.csv").path)).lines()
        val labels = csv.drop(1).filter { it.isNotBlank() }.map { csvFields(it) }
        val header = csv.first().trim().split(",")
        val byFile = labels.map { header.zip(it).toMap() }.groupBy { it.getValue("file") }

        val out = StringBuilder("file\trow\tcol\toutcome\tgot\texact\tlines\n")
        val counts = sortedMapOf<String, Int>()
        var totalMs = 0L
        for ((file, expected) in byFile) {
            val bitmap = shellBytes(File(dir, file).path).let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.fitTo(maxSide) ?: continue
            val t0 = SystemClock.elapsedRealtime()
            val text = Tasks.await(ocr.process(InputImage.fromBitmap(bitmap, 0)))
            val lines = text.textBlocks.flatMap { it.lines }.mapNotNull { l ->
                l.boundingBox?.let { OcrLine(l.text, it.left, it.top, it.right, it.bottom, l.angle) }
            }
            val t1 = SystemClock.elapsedRealtime()
            val art = ArtSampler { x, y -> bitmap.getPixel(x.coerceIn(0, bitmap.width - 1), y.coerceIn(0, bitmap.height - 1)) and 0xFFFFFF }
            val cells = BinderPage.split(lines)
            val remaining = expected.toMutableList()
            for (cell in cells) {
                var result = recognizer.recognize(cell.lines, art)
                var cellLines = cell.lines
                // Segunda pasada: el OCR de la foto entera lee peor la letra pequeña (número de
                // coleccionista); se vuelve a leer solo esa carta, recortada.
                if (recrop && (result == null || !result.exact)) {
                    val again = ocrCrop(ocr, bitmap, cell.lines)
                    val second = recognizer.recognize(again, art)
                    if (second != null && (result == null || (second.exact && !result.exact))) {
                        counts.merge(if (result == null) "recorte_lee" else "recorte_exacta", 1, Int::plus)
                        result = second
                        cellLines = again
                    }
                }
                val sameName = result?.let { r -> remaining.firstOrNull { it["name"] == r.name } }
                val samePrinting = result?.let { r ->
                    remaining.firstOrNull { it["card_id"] == r.printing.id ||
                        printingKey(it["set_code"].orEmpty(), it["collector_number"].orEmpty()) == printingKey(r.printing.setCode, r.printing.collectorNumber) }
                }
                val outcome = when {
                    result == null -> "no_leida"
                    samePrinting != null && result.exact -> "exacta"
                    samePrinting != null -> "dudosa_acierta"
                    sameName != null && !result.exact -> "dudosa_revisar"
                    sameName != null -> "CONFIADA_MAL"
                    else -> "nombre_mal"
                }
                (samePrinting ?: sameName)?.let { remaining.remove(it) }
                counts.merge(outcome, 1, Int::plus)
                out.append(listOf(file, cell.row, cell.col, outcome,
                    result?.let { "${it.name} [${it.printing.setCode} ${it.printing.collectorNumber}]" } ?: "",
                    result?.exact ?: "",
                    cellLines.sortedBy { it.top }.joinToString(" | ") { it.text.replace('\t', ' ') }).joinToString("\t")).append('\n')
            }
            for (miss in remaining) {
                counts.merge("perdida", 1, Int::plus)
                out.append("$file\t${miss["row"]}\t${miss["col"]}\tperdida\t${miss["name"]} [${miss["set_code"]} ${miss["collector_number"]}]\t\t\n")
            }
            counts.merge("cartas", expected.size, Int::plus)
            counts.merge("celdas", cells.size, Int::plus)
            val ms = SystemClock.elapsedRealtime() - t0
            totalMs += ms
            Log.i("BinderEval", "$file: ${cells.size} celdas, ocr ${t1 - t0} ms, total $ms ms")
        }
        counts["ms_por_pagina"] = (totalMs / byFile.size.coerceAtLeast(1)).toInt()
        val summary = counts.entries.joinToString("\n") { "${it.key}\t${it.value}" }
        File(filesDir, "binder_$subset.tsv").writeText(out.toString())
        File(filesDir, "binder_${subset}_summary.tsv").writeText(summary + "\n")
        ocr.close()
    }

    /** Como en RecognitionEval: The List ("plst ORI-123") y las variantes ★ cuentan como la original. */
    private fun printingKey(set: String, number: String): String {
        if (set == "plst" && '-' in number) {
            val (s, n) = number.split('-', limit = 2)
            return "${s.lowercase()}:${n.trimStart('0')}"
        }
        return "$set:${number.trimEnd('★').trimStart('0')}"
    }

    /** OCR de la zona de una carta (las líneas que se le asignaron, con margen), en coordenadas de [bitmap]. */
    private fun ocrCrop(ocr: com.google.mlkit.vision.text.TextRecognizer, bitmap: Bitmap, lines: List<OcrLine>): List<OcrLine> {
        val l = lines.minOf { it.left }; val t = lines.minOf { it.top }
        val r = lines.maxOf { it.right }; val b = lines.maxOf { it.bottom }
        val mx = (r - l) * 0.06f; val my = (b - t) * 0.04f
        val x0 = (l - mx).toInt().coerceIn(0, bitmap.width - 1)
        val y0 = (t - my).toInt().coerceIn(0, bitmap.height - 1)
        val x1 = (r + mx).toInt().coerceIn(x0 + 1, bitmap.width)
        val y1 = (b + my).toInt().coerceIn(y0 + 1, bitmap.height)
        val crop = Bitmap.createBitmap(bitmap, x0, y0, x1 - x0, y1 - y0)
        val text = Tasks.await(ocr.process(InputImage.fromBitmap(crop, 0)))
        return text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
            line.boundingBox?.let { OcrLine(line.text, it.left + x0, it.top + y0, it.right + x0, it.bottom + y0, line.angle) }
        }
    }

    /**
     * Los ficheros que copia adb (dueño: shell) no siempre los puede abrir la app en
     * Android/data; el shell sí, así que se leen a través de él.
     */
    private fun shellBytes(path: String): ByteArray {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("cat $path")
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
    }

    private fun Bitmap.fitTo(maxSide: Int): Bitmap {
        val longest = maxOf(width, height)
        if (longest <= maxSide) return this
        val s = maxSide.toFloat() / longest
        return Bitmap.createScaledBitmap(this, (width * s).toInt(), (height * s).toInt(), true)
    }

    private fun csvFields(line: String): List<String> {
        val fields = mutableListOf<String>()
        val sb = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                quoted && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { fields.add(sb.toString()); sb.clear() }
                c != '\r' -> sb.append(c)
            }
            i++
        }
        fields.add(sb.toString())
        return fields
    }
}
