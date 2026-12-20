package com.hernan.mtgscanner

import com.hernan.mtgscanner.scan.BinderPage
import com.hernan.mtgscanner.scan.OcrLine
import kotlin.test.Test
import kotlin.test.assertEquals

class BinderPageTest {

    /** Las líneas de una carta de 630×880 px con la esquina en (x, y), como las da el OCR. */
    private fun card(name: String, x: Int, y: Int, vanilla: Boolean = false): List<OcrLine> = buildList {
        add(OcrLine(name, x + 40, y + 35, x + 400, y + 80))
        add(OcrLine("Creature — Elf", x + 40, y + 495, x + 450, y + 535))
        if (!vanilla) {
            add(OcrLine("Flying, trample", x + 45, y + 570, x + 560, y + 605))
            add(OcrLine("Draw a card.", x + 45, y + 615, x + 400, y + 650))
        }
        add(OcrLine("2/2", x + 520, y + 790, x + 580, y + 825))
        add(OcrLine("123/274 R", x + 30, y + 830, x + 200, y + 855))
    }

    @Test fun threeByThree() {
        val pitchX = 670
        val pitchY = 920
        val lines = (0 until 3).flatMap { r ->
            (0 until 3).flatMap { c -> card("Card $r$c", 60 + c * pitchX, 100 + r * pitchY, vanilla = (r + c) % 2 == 0) }
        }
        val cells = BinderPage.split(lines)
        assertEquals(9, cells.size)
        for (cell in cells) {
            val name = cell.lines.minByOrNull { it.top }!!.text
            assertEquals("Card ${cell.row}${cell.col}", name)
            assertEquals(6 - if ((cell.row + cell.col) % 2 == 0) 2 else 0, cell.lines.size)
        }
    }

    @Test fun emptyPocketAndMissingColumn() {
        val lines = card("A", 60, 100) + card("B", 60 + 2 * 670, 100) + card("C", 60, 100 + 2 * 920)
        val cells = BinderPage.split(lines)
        assertEquals(listOf("A" to (0 to 0), "B" to (0 to 2), "C" to (2 to 0)),
            cells.map { c -> c.lines.minByOrNull { it.top }!!.text to (c.row to c.col) })
    }

    /** La misma página girada [deg] grados en el sentido del reloj, con cajas como las del OCR. */
    private fun rotated(lines: List<OcrLine>, deg: Double): List<OcrLine> {
        val a = deg * kotlin.math.PI / 180
        fun rot(x: Int, y: Int) = (x * kotlin.math.cos(a) - y * kotlin.math.sin(a)) to (x * kotlin.math.sin(a) + y * kotlin.math.cos(a))
        return lines.map { l ->
            val pts = listOf(rot(l.left, l.top), rot(l.right, l.top), rot(l.right, l.bottom), rot(l.left, l.bottom))
            OcrLine(l.text, pts.minOf { it.first }.toInt() + 400, pts.minOf { it.second }.toInt() + 100,
                pts.maxOf { it.first }.toInt() + 400, pts.maxOf { it.second }.toInt() + 100, deg.toFloat())
        }
    }

    @Test fun tiltedPage() {
        for (deg in listOf(-5.0, 4.0)) {
            val lines = (0 until 3).flatMap { r ->
                (0 until 3).flatMap { c -> card("Card $r$c", 60 + c * 670, 100 + r * 920, vanilla = (r + c) % 2 == 0) }
            }
            val cells = BinderPage.split(rotated(lines, deg))
            assertEquals(9, cells.size, "$deg")
            for (cell in cells) assertEquals("Card ${cell.row}${cell.col}", cell.lines.minByOrNull { it.top }!!.text.let { t ->
                // Inclinada, la línea más alta puede no ser el nombre: se busca por el texto.
                cell.lines.first { it.text.startsWith("Card") }.text
            }, "$deg")
            assert(cells.all { c -> c.lines.count { it.text.startsWith("Card") } == 1 }) { "$deg" }
        }
    }
}
