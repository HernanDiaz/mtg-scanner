package com.hernan.mtgscanner.data

/**
 * "¿Qué me falta para este mazo?": compara una lista de mazo con la colección.
 * Cuenta por nombre de carta: para jugar da igual la edición.
 */
object DeckCheck {

    data class Line(
        val name: String,
        /** Impresión con que se muestra y se calcula el precio (la del fichero o la más común). */
        val printing: CardPrinting,
        val wanted: Int,
        val owned: Int,
    ) {
        val missing get() = maxOf(0, wanted - owned)
    }

    data class Result(val lines: List<Line>, val failed: List<CollectionImport.Row>) {
        val missing get() = lines.filter { it.missing > 0 }
        val complete get() = lines.filter { it.missing == 0 }
        val wantedCards get() = lines.sumOf { it.wanted }
        val ownedCards get() = lines.sumOf { minOf(it.owned, it.wanted) }
        val missingCards get() = lines.sumOf { it.missing }

        /** Coste de lo que falta, con [price] por impresión; null si no se conoce ningún precio. */
        fun missingCost(price: (CardPrinting) -> Double?): Double? {
            val known = missing.mapNotNull { l -> price(l.printing)?.let { it * l.missing } }
            return if (known.isEmpty()) null else known.sum()
        }

        /**
         * Formatos en los que el mazo se puede jugar: todas sus cartas legales y sin pasarse de
         * copias (las restringidas, una; en Commander, una de cada; en los demás, cuatro), salvo
         * las tierras básicas y las cartas que permiten tener las que quieras.
         */
        fun legalFormats(): List<String> = if (lines.isEmpty()) emptyList() else Legality.FORMATS.filter { f ->
            lines.all { l ->
                when (Legality.status(l.printing.legality, f)) {
                    Legality.Status.LEGAL -> l.wanted <= maxCopies(l.name, f)
                    Legality.Status.RESTRICTED -> l.wanted <= 1
                    else -> false
                }
            }
        }

        /** "4 Lightning Bolt", una por línea: se pega en la lista de deseados de Cardmarket. */
        fun missingAsText() = missing.joinToString("\n") { "${it.missing} ${it.name}" }
    }

    /** Tierras básicas: se pueden tener las que se quiera en cualquier formato. */
    private val BASICS = setOf("Plains", "Island", "Swamp", "Mountain", "Forest", "Wastes") +
        setOf("Plains", "Island", "Swamp", "Mountain", "Forest").map { "Snow-Covered $it" }

    /** Cartas que dicen que un mazo puede tener cualquier número de copias (o un tope propio). */
    private val ANY_NUMBER = mapOf(
        "Relentless Rats" to Int.MAX_VALUE, "Rat Colony" to Int.MAX_VALUE, "Shadowborn Apostle" to Int.MAX_VALUE,
        "Persistent Petitioners" to Int.MAX_VALUE, "Dragon's Approach" to Int.MAX_VALUE,
        "Slime Against Humanity" to Int.MAX_VALUE, "Hare Apparent" to Int.MAX_VALUE,
        "Templar Knight" to Int.MAX_VALUE, "Tempest Hawk" to Int.MAX_VALUE, "Cid, Timeless Artificer" to Int.MAX_VALUE,
        "Seven Dwarves" to 7, "Nazgûl" to 9,
    )

    /** Copias de una carta que admite un formato. */
    fun maxCopies(name: String, format: String): Int = when {
        name in BASICS -> Int.MAX_VALUE
        name in ANY_NUMBER -> ANY_NUMBER.getValue(name)
        format == "commander" -> 1
        else -> 4
    }

    /** [ownedByName]: copias de cada carta en la colección (en cualquier edición y mazo). */
    fun check(resolved: CollectionImport.Result, ownedByName: Map<String, Int>): Result {
        val lines = resolved.items.groupBy { it.card.name }.map { (name, items) ->
            Line(name, items.first().card, wanted = items.sumOf { it.quantity }, owned = ownedByName[name] ?: 0)
        }.sortedWith(compareByDescending<Line> { it.missing > 0 }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        return Result(lines, resolved.failed)
    }
}
