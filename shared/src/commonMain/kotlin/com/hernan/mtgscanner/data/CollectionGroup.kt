package com.hernan.mtgscanner.data

/** Una fila de la colección: copias de la misma impresión, acabado, estado, idioma, revisión y mazo. */
data class CollectionGroup(
    val cardId: String,
    val name: String,
    val setCode: String,
    val collectorNumber: String,
    val foil: Boolean,
    val condition: String,
    /** Idioma de la carta física: "en", "es". */
    val lang: String,
    val quantity: Int,
    val needsReview: Boolean,
    val unitPrice: Double?,
    val lastEntryId: Long,
    /** Miniatura de la ilustración de la foto (la del último escaneo), para ordenar ediciones por parecido. */
    val art: ByteArray? = null,
    val deckId: Long? = null,
    val colors: String = "",
    /** Marcadas para cambio o venta. */
    val forTrade: Boolean = false,
    /** Lo pagado por las [paidCount] copias que tienen precio de compra (en la moneda que se ve). */
    val paidTotal: Double? = null,
    val paidCount: Int = 0,
) {
    /** Precio de compra medio por copia, si alguna lo tiene. */
    val paidUnit: Double? get() = if (paidCount > 0 && paidTotal != null) paidTotal / paidCount else null

    val smallImageUrl get() = "https://cards.scryfall.io/small/front/${cardId[0]}/${cardId[1]}/$cardId.jpg"
}

/** Una copia y lo que la agrupa en una línea exportada ([CollectionExport.lines]). */
data class EntryKey(
    val id: Long, val cardId: String, val foil: Boolean, val condition: String, val lang: String,
    val deckId: Long?, val needsReview: Boolean, val forTrade: Boolean = false,
)
