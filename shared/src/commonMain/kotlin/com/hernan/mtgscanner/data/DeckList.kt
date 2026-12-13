package com.hernan.mtgscanner.data

/**
 * La lista de un mazo: las cartas que lleva (comandante, principal y banquillo), se tengan
 * o no. Se compara con las copias físicas: las que están en el mazo, las que hay en la
 * colección fuera de él y las que faltan. Cuenta por nombre: para jugar da igual la edición.
 */
object DeckList {

    enum class Section { COMMANDER, MAIN, SIDE }

    /** Una línea guardada. [cardId]: la impresión elegida (para la imagen y el precio). */
    data class Entry(val name: String, val section: Section, val quantity: Int, val cardId: String? = null)

    /** Tipo principal de una carta, en el orden en que se agrupan en la lista. */
    enum class Kind { CREATURE, PLANESWALKER, BATTLE, INSTANT, SORCERY, ARTIFACT, ENCHANTMENT, LAND, OTHER }

    /** "Legendary Creature — Goblin" → CREATURE. Una tierra que también es otra cosa cuenta como tierra. */
    fun kind(typeLine: String?): Kind {
        val front = typeLine?.substringBefore("—")?.substringBefore(" // ") ?: return Kind.OTHER
        val words = front.split(' ', '-').map { it.trim().lowercase() }.toSet()
        return when {
            "land" in words -> Kind.LAND
            "creature" in words -> Kind.CREATURE
            "planeswalker" in words -> Kind.PLANESWALKER
            "battle" in words -> Kind.BATTLE
            "instant" in words -> Kind.INSTANT
            "sorcery" in words -> Kind.SORCERY
            "artifact" in words -> Kind.ARTIFACT
            "enchantment" in words -> Kind.ENCHANTMENT
            else -> Kind.OTHER
        }
    }

    /** Una línea con lo que se tiene de ella. */
    data class Line(
        val entry: Entry,
        val printing: CardPrinting?,
        val oracle: Catalog.Oracle?,
        /** Copias que ya están en este mazo. */
        val inDeck: Int,
        /** Copias en la colección fuera de este mazo (en otro mazo o sin mazo). */
        val elsewhere: Int,
    ) {
        val name get() = entry.name
        val quantity get() = entry.quantity
        val missing get() = maxOf(0, quantity - inDeck - elsewhere)
        val kind get() = kind(oracle?.type)
    }

    /**
     * Reparte las copias que se tienen entre las líneas: primero el comandante, luego el
     * principal y el banquillo; primero las del mazo y luego las de fuera.
     */
    fun lines(
        entries: List<Entry>,
        inDeckByName: Map<String, Int>,
        ownedByName: Map<String, Int>,
        printing: (Entry) -> CardPrinting?,
        oracle: (String) -> Catalog.Oracle?,
    ): List<Line> {
        val leftInDeck = inDeckByName.toMutableMap()
        val leftElsewhere = ownedByName.mapValues { (n, total) -> maxOf(0, total - (inDeckByName[n] ?: 0)) }.toMutableMap()
        return entries.sortedBy { it.section.ordinal }.map { e ->
            val here = minOf(e.quantity, leftInDeck[e.name] ?: 0)
            leftInDeck[e.name] = (leftInDeck[e.name] ?: 0) - here
            val other = minOf(e.quantity - here, leftElsewhere[e.name] ?: 0)
            leftElsewhere[e.name] = (leftElsewhere[e.name] ?: 0) - other
            Line(e, printing(e), oracle(e.name), here, other)
        }
    }

    /**
     * Curva de maná de las cartas que no son tierras (sin banquillo): copias por valor de
     * maná, de 0 a 7 (7 = siete o más).
     */
    fun curve(lines: List<Line>): IntArray {
        val out = IntArray(8)
        for (l in lines) {
            if (l.entry.section == Section.SIDE || l.oracle == null || l.kind == Kind.LAND) continue
            out[l.oracle.cmc.toInt().coerceIn(0, 7)] += l.quantity
        }
        return out
    }

    /** Valor de maná medio de las cartas que no son tierras (sin banquillo); null si no se sabe. */
    fun averageCmc(lines: List<Line>): Double? {
        val spells = lines.filter { it.entry.section != Section.SIDE && it.oracle != null && it.kind != Kind.LAND }
        val n = spells.sumOf { it.quantity }
        return if (n == 0) null else spells.sumOf { it.oracle!!.cmc * it.quantity } / n
    }

    /** Cartas fuera de la identidad de color del comandante (o comandantes); nada sin comandante o sin datos. */
    fun outsideIdentity(lines: List<Line>): List<Line> {
        val commanders = lines.filter { it.entry.section == Section.COMMANDER }
        if (commanders.isEmpty() || commanders.any { it.oracle?.identity == null }) return emptyList()
        val allowed = commanders.flatMap { it.oracle!!.identity!!.toList() }.toSet()
        return lines.filter { l ->
            l.entry.section == Section.MAIN && l.oracle?.identity?.any { it !in allowed } == true
        }
    }

    /** "{2}{R}{R}" → "2RR"; "{G/U}" → "G/U". */
    fun shortCost(cost: String): String = cost.replace("{", "").replace("}", "")

    // ------------------------------------------------------------------ texto

    /**
     * Separa una lista de mazo por secciones: cabeceras "Commander", "Deck", "Sideboard"...
     * (con o sin ":"), o, sin cabeceras, un bloque separado por una línea vacía al final
     * (el banquillo en MTGO y Arena). "Maybeboard" se ignora.
     */
    fun sections(text: String): List<Pair<Section, String>> {
        val lines = text.removePrefix("﻿").lines()
        val headed = lines.any { header(it) != null }
        val out = mutableListOf<Pair<Section, StringBuilder>>()
        var current: Section? = Section.MAIN
        var sb = StringBuilder().also { out += Section.MAIN to it }
        var blankAfterCards = false
        for (raw in lines) {
            val line = raw.trim()
            val h = header(line)
            when {
                h != null -> {
                    current = h.takeIf { it != SKIP }?.let { Section.valueOf(it) }
                    if (current != null) sb = StringBuilder().also { out += current!! to it }
                    blankAfterCards = false
                }
                line.isEmpty() -> if (sb.isNotBlank()) blankAfterCards = true
                current == null -> {}
                else -> {
                    if (!headed && blankAfterCards && current == Section.MAIN) {
                        current = Section.SIDE
                        sb = StringBuilder().also { out += Section.SIDE to it }
                    }
                    blankAfterCards = false
                    sb.appendLine(line)
                }
            }
        }
        return out.filter { it.second.isNotBlank() }.map { it.first to it.second.toString() }
    }

    private const val SKIP = "SKIP"

    private fun header(line: String): String? = when (line.trim().trimEnd(':').trim().lowercase()) {
        "commander", "commanders", "comandante", "comandantes" -> "COMMANDER"
        "deck", "mainboard", "main", "mazo", "principal" -> "MAIN"
        "sideboard", "side", "banquillo", "companion", "compañero" -> "SIDE"
        "maybeboard", "considering", "quizás", "quizas" -> SKIP
        else -> null
    }

    /** Lee una lista de mazo (texto o CSV) por secciones: sus líneas y las que no se encontraron. */
    fun read(text: String, lookup: CollectionImport.Lookup): Pair<List<Entry>, List<CollectionImport.Row>> {
        val parts = sections(text).map { (section, part) ->
            section to CollectionImport.resolve(CollectionImport.parse(part), lookup)
        }
        return fromImport(parts) to parts.flatMap { it.second.failed }
    }

    /** Las líneas de un mazo leído de un texto, juntando las repetidas de cada sección. */
    fun fromImport(parts: List<Pair<Section, CollectionImport.Result>>): List<Entry> =
        parts.flatMap { (section, r) ->
            r.items.groupBy { it.card.name }.map { (name, items) ->
                Entry(name, section, items.sumOf { it.quantity }, items.first().card.id)
            }
        }.groupBy { it.name to it.section }.map { (_, same) -> same.first().copy(quantity = same.sumOf { it.quantity }) }

    /** Texto para pegar en Moxfield, Arena o Cardmarket ("Commander", "Deck" y "Sideboard"). */
    fun toText(entries: List<Entry>): String = Section.entries.mapNotNull { s ->
        val part = entries.filter { it.section == s }.sortedBy { it.name.lowercase() }
        if (part.isEmpty()) null else {
            val title = when (s) { Section.COMMANDER -> "Commander"; Section.MAIN -> "Deck"; Section.SIDE -> "Sideboard" }
            title + "\n" + part.joinToString("\n") { "${it.quantity} ${it.name}" }
        }
    }.joinToString("\n\n")
}
