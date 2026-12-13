package com.hernan.mtgscanner.data

/**
 * "Tengo 180 de 291 cartas de Foundations": cuánto falta para completar cada edición.
 * Cuenta impresiones distintas (da igual cuántas copias, el idioma o si son foil).
 * La edición "principal" son las cartas numeradas hasta el total impreso en ellas
 * ("/291"); las de más (sin borde, arte extendido...) se cuentan aparte.
 */
object SetCompletion {

    data class Progress(
        val code: String,
        val name: String,
        val releasedAt: String?,
        /** Cartas de la edición principal. */
        val total: Int,
        /** Cuántas de ellas tienes. */
        val owned: Int,
        /** Cartas de fuera de la edición principal que tienes (variantes, promos numeradas aparte). */
        val extras: Int,
    ) {
        val percent get() = if (total == 0) 0 else owned * 100 / total
        val complete get() = total > 0 && owned >= total
    }

    /** Una carta de la edición y cuántas copias tienes (0 = te falta). */
    data class Card(val printing: CardPrinting, val copies: Int, val main: Boolean)

    /** ¿Es de la edición principal? Con el total impreso conocido, las numeradas hasta él. */
    fun isMain(p: CardPrinting): Boolean = isMain(p.numberNorm, p.setSize)

    fun isMain(numberNorm: String, setSize: Int?): Boolean {
        val size = setSize ?: return true
        val n = numberNorm.toIntOrNull() ?: return false
        return n in 1..size
    }

    /**
     * Progreso de una edición: [cards] son sus impresiones (id y número sin ceros) y
     * [setSize] el total impreso; [ownedIds], las impresiones que tienes.
     */
    fun progress(
        code: String, name: String, released: String?, setSize: Int?,
        cards: List<Pair<String, String>>, ownedIds: Set<String>,
    ): Progress {
        val (main, extra) = cards.partition { isMain(it.second, setSize) }
        // Sin ninguna carta "principal" (ediciones raras sin total impreso fiable): todas cuentan.
        val base = main.ifEmpty { extra }
        val rest = if (main.isEmpty()) emptyList() else extra
        return Progress(
            code = code, name = name, releasedAt = released,
            total = base.size,
            owned = base.count { it.first in ownedIds },
            extras = rest.count { it.first in ownedIds },
        )
    }

    /** Cartas de la edición en orden de número, con las copias que tienes de cada una. */
    fun cards(cards: List<CardPrinting>, copies: Map<String, Int>): List<Card> {
        val anyMain = cards.any(::isMain)
        return cards.sortedWith(compareBy<CardPrinting>({ it.numberNorm.toIntOrNull() ?: Int.MAX_VALUE }, { it.collectorNumber }))
            .map { Card(it, copies[it.id] ?: 0, main = !anyMain || isMain(it)) }
    }
}
