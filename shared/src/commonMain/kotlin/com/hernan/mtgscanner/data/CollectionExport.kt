package com.hernan.mtgscanner.data

/**
 * Exportar la colección. Las funciones son puras (texto de entrada, texto de
 * salida) para poder probarlas; compartir el resultado lo hace la interfaz.
 */
object CollectionExport {

    enum class Format(val extension: String, val mime: String) {
        CSV("csv", "text/csv"),
        MOXFIELD("csv", "text/csv"),
        TEXT("txt", "text/plain"),
    }

    /** Carpeta de las fotos dentro del zip exportado. */
    const val PHOTOS_FOLDER = "fotos"

    /** "Lightning Bolt (M11 149) 1234.jpg": se entiende qué es al abrir el zip. */
    fun photoName(entryId: Long, line: Line): String {
        val safe = line.name.replace(Regex("[\\\\/:*?\"<>|]"), "").take(60)
        return "$safe (${line.setCode.uppercase()} ${line.collectorNumber}) $entryId.jpg"
    }

    /** Una línea exportada: copias de la misma impresión, acabado, estado e idioma. */
    data class Line(
        val cardId: String,
        val name: String,
        val setCode: String,
        val setName: String,
        val collectorNumber: String,
        val foil: Boolean,
        val condition: String,
        val lang: String,
        val quantity: Int,
        val unitPrice: Double?,
        val deck: String? = null,
        val needsReview: Boolean = false,
        /** Fotos de estas copias, como se llaman en el zip ([CardPhotos]). */
        val photos: List<String> = emptyList(),
        /** Para cambio o venta. */
        val forTrade: Boolean = false,
        /** Precio de compra medio por copia (en la moneda exportada); null si no se apuntó. */
        val paid: Double? = null,
    )

    /**
     * Pone a cada línea los nombres de las fotos de sus copias. Devuelve las líneas y
     * qué foto (por copia) va con qué nombre. [detailed] como en [lines].
     */
    fun withPhotos(
        lines: List<Line>,
        entries: List<EntryKey>,
        detailed: Boolean,
        deckName: (Long?) -> String?,
        hasPhoto: (Long) -> Boolean,
    ): Pair<List<Line>, Map<Long, String>> {
        fun key(cardId: String, foil: Boolean, condition: String, lang: String, deck: String?, review: Boolean, trade: Boolean) =
            listOf(cardId, foil, condition, lang, trade) + if (detailed) listOf(deck, review) else emptyList()
        val byLine = entries.filter { hasPhoto(it.id) }.groupBy {
            key(it.cardId, it.foil, it.condition, it.lang, deckName(it.deckId), it.needsReview, it.forTrade)
        }
        val names = LinkedHashMap<Long, String>()
        val out = lines.map { l ->
            val ids = byLine[key(l.cardId, l.foil, l.condition, l.lang, l.deck, l.needsReview, l.forTrade)].orEmpty().map { it.id }.sorted()
            if (ids.isEmpty()) l else l.copy(photos = ids.map { id -> photoName(id, l).also { names[id] = it } })
        }
        return out to names
    }

    /**
     * Líneas a exportar. Con [detailed] (nuestro CSV, que sirve de copia de
     * seguridad) se separan por mazo y por revisar; si no, se juntan: a Moxfield
     * o a una lista de texto no les importa.
     */
    fun lines(
        groups: List<CollectionGroup>,
        setName: (String) -> String,
        deckName: (Long?) -> String? = { null },
        detailed: Boolean = false,
    ): List<Line> =
        groups.groupBy {
            listOf(it.cardId, it.foil, it.condition, it.lang, it.forTrade) + if (detailed) listOf(it.deckId, it.needsReview) else emptyList()
        }.values.map { same ->
            val g = same.first()
            val paidCount = same.sumOf { it.paidCount }
            Line(g.cardId, g.name, g.setCode, setName(g.setCode), g.collectorNumber, g.foil, g.condition,
                g.lang, same.sumOf { it.quantity }, g.unitPrice,
                deck = if (detailed) deckName(g.deckId) else null, needsReview = detailed && g.needsReview,
                forTrade = g.forTrade,
                paid = if (paidCount == 0) null else same.sumOf { it.paidTotal ?: 0.0 } / paidCount)
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, Line::name).thenBy { it.setCode }.thenBy { it.deck.orEmpty() })

    fun render(format: Format, lines: List<Line>, currency: Currency, english: Boolean = false): String = when (format) {
        Format.CSV -> csv(lines, currency, english)
        Format.MOXFIELD -> moxfield(lines)
        Format.TEXT -> text(lines)
    }

    /**
     * Todo, con precios. Separador coma y punto decimal: lo abre bien cualquier hoja
     * de cálculo. Lleva todo lo necesario para volver a importarlo (CollectionImport),
     * así que es también la copia de seguridad.
     */
    fun csv(lines: List<Line>, currency: Currency, english: Boolean = false): String = buildString {
        val c = currency.name
        // La columna de fotos solo si hay fotos (exportación en zip con ellas).
        val photos = lines.any { it.photos.isNotEmpty() }
        val photosHeader = if (!photos) emptyArray() else arrayOf(if (english) "Photos" else "Fotos")
        if (english) {
            row("Quantity", "Name", "Set name", "Set code", "Number", "Language", "Condition", "Foil", "Deck", "Needs review",
                "Unit price ($c)", "Total price ($c)", "Scryfall ID", "For trade", "Purchase price ($c)", *photosHeader)
        } else {
            row("Cantidad", "Nombre", "Edición", "Código", "Número", "Idioma", "Estado", "Foil", "Mazo", "Por revisar",
                "Precio unidad ($c)", "Precio total ($c)", "Scryfall ID", "Para cambio", "Precio de compra ($c)", *photosHeader)
        }
        val yes = if (english) "yes" else "sí"
        for (l in lines) {
            val photoCell = if (!photos) emptyArray() else arrayOf(l.photos.joinToString("; ") { "$PHOTOS_FOLDER/$it" })
            row(l.quantity.toString(), l.name, l.setName, l.setCode.uppercase(), l.collectorNumber,
                l.lang.uppercase(), l.condition, if (l.foil) yes else "no", l.deck.orEmpty(), if (l.needsReview) yes else "",
                l.unitPrice?.let(::money) ?: "", l.unitPrice?.let { money(it * l.quantity) } ?: "", l.cardId,
                if (l.forTrade) yes else "", l.paid?.let(::money) ?: "", *photoCell)
        }
    }

    /** Formato de importación de colecciones de Moxfield. */
    fun moxfield(lines: List<Line>): String = buildString {
        row("Count", "Tradelist Count", "Name", "Edition", "Condition", "Language", "Foil", "Tags",
            "Last Modified", "Collector Number", "Purchase Price")
        for (l in lines) {
            row(l.quantity.toString(), if (l.forTrade) l.quantity.toString() else "0", l.name, l.setCode.lowercase(), MOXFIELD_CONDITION[l.condition] ?: "Near Mint",
                LANGUAGE_NAME[l.lang] ?: "English", if (l.foil) "foil" else "", "", "", l.collectorNumber, l.paid?.let(::money) ?: "")
        }
    }

    /** "2 Lightning Bolt (M11) 149", una línea por impresión, como las listas de mazos. */
    fun text(lines: List<Line>): String = lines.joinToString("\n") { l ->
        val extras = listOfNotNull(if (l.foil) "*F*" else null, if (l.lang != "en") l.lang.uppercase() else null)
        "${l.quantity} ${l.name} (${l.setCode.uppercase()}) ${l.collectorNumber}" +
            if (extras.isEmpty()) "" else " " + extras.joinToString(" ")
    } + "\n"

    private fun StringBuilder.row(vararg fields: String) {
        append(fields.joinToString(",") { quote(it) }).append("\r\n")
    }

    /** Comillas si hace falta ("Borborygmos, Enraged" lleva coma). */
    private fun quote(s: String) =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    private fun money(v: Double) = v.fixed(2)

    /** Estados de Cardmarket -> nombres de Moxfield. */
    private val MOXFIELD_CONDITION = mapOf(
        "M" to "Mint", "NM" to "Near Mint", "EX" to "Good (Lightly Played)", "GD" to "Good (Lightly Played)",
        "LP" to "Played", "PL" to "Heavily Played", "PO" to "Damaged",
    )

    private val LANGUAGE_NAME = mapOf("en" to "English", "es" to "Spanish")
}
