package com.hernan.mtgscanner.data

import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Qué parte de la colección se está viendo (y se exporta). */
data class CollectionFilter(
    val query: String = "",
    val onlyPending: Boolean = false,
    /** null = toda la colección; [CollectionStore.NO_DECK] = cartas sin mazo; si no, ese mazo. */
    val deckId: Long? = null,
    /** Colores "WUBRG" y "C" (incolora): se muestran las cartas de cualquiera de ellos. */
    val colors: Set<Char> = emptySet(),
    /** Solo cartas que se pueden jugar en este formato ([Legality.FORMATS]); null = todas. */
    val format: String? = null,
    /** Solo las cartas marcadas para cambio o venta. */
    val forTrade: Boolean = false,
    /** Nombres (en inglés) que también casan con [query] en otro idioma ("rayo" -> Lightning Bolt). */
    val alsoNames: List<String> = emptyList(),
)

/**
 * La colección del usuario. Cada escaneo es una fila en `entries` (una carta
 * física); los precios se guardan aparte (uno por impresión) para actualizarlos.
 * Cada carta física puede estar en un mazo (`decks`) o en ninguno.
 */
class CollectionStore(private val db: Db) : AutoCloseable {

    init {
        db.migrate(VERSION, ::onCreate, ::onUpgrade)
    }

    // Los mismos nombres que en SQLiteOpenHelper: es una única conexión.
    /** Como en SQLiteOpenHelper (las pruebas lo usan para preparar datos); es una única conexión. */
    val writableDatabase get() = db
    private val readableDatabase get() = db

    override fun close() = db.close()

    /**
     * Porcentaje del precio según el estado ("EX" -> 85); null = el precio tal cual.
     * Lo fija la app según los ajustes; afecta al valor de la colección, no a los
     * precios por carta guardados.
     */
    @Volatile
    var conditionFactors: Map<String, Int>? = null
        set(value) {
            if (field != value) { field = value; changed() }
        }

    /** Se incrementa en cada cambio para que la UI vuelva a consultar. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    data class Summary(
        val cards: Int, val total: Double, val pendingReview: Int,
        /** Copias con precio de compra (en la moneda que se ve), lo pagado por ellas y lo que valen ahora. */
        val paidCards: Int = 0, val paid: Double = 0.0, val paidValue: Double = 0.0,
        /** Copias marcadas para cambio o venta. */
        val forTrade: Int = 0,
    ) {
        /** Ganancia (o pérdida) de las copias con precio de compra. */
        val gain get() = paidValue - paid
    }

    data class Deck(val id: Long, val name: String, val cards: Int)

    enum class Sort { RECENT, VALUE, NAME }

    private fun onCreate(db: Db) {
        db.execSQL(
            """
            CREATE TABLE entries (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                card_id TEXT NOT NULL,
                name TEXT NOT NULL,
                set_code TEXT NOT NULL,
                collector_number TEXT NOT NULL,
                foil INTEGER NOT NULL,
                condition TEXT NOT NULL,
                lang TEXT NOT NULL DEFAULT 'en',
                needs_review INTEGER NOT NULL,
                added_at INTEGER NOT NULL,
                art BLOB,
                deck_id INTEGER,
                colors TEXT,
                legal INTEGER,
                paid REAL,
                paid_cur TEXT,
                for_trade INTEGER NOT NULL DEFAULT 0
            )
            """
        )
        db.execSQL("CREATE INDEX entries_card ON entries (card_id)")
        db.execSQL(
            """
            CREATE TABLE prices (
                card_id TEXT PRIMARY KEY,
                eur REAL, eur_foil REAL, usd REAL, usd_foil REAL,
                updated_at INTEGER NOT NULL,
                cm_id INTEGER,
                eur_low REAL, eur_low_foil REAL, eur_avg30 REAL, eur_avg30_foil REAL
            )
            """
        )
        createDecksTable(db)
        createWishlistTable(db)
        createHistoryTables(db)
        addAlerts(db)
        createDeckListTable(db)
    }

    private fun onUpgrade(db: Db, oldVersion: Int, @Suppress("UNUSED_PARAMETER") newVersion: Int) {
        // v2: idioma de cada carta; las ya escaneadas quedan en inglés.
        if (oldVersion < 2) db.execSQL("ALTER TABLE entries ADD COLUMN lang TEXT NOT NULL DEFAULT 'en'")
        // v3: miniatura de la ilustración fotografiada.
        if (oldVersion < 3) db.execSQL("ALTER TABLE entries ADD COLUMN art BLOB")
        // v4: mazos y colores (los colores de las cartas ya escaneadas los rellena backfillColors).
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE entries ADD COLUMN deck_id INTEGER")
            db.execSQL("ALTER TABLE entries ADD COLUMN colors TEXT")
            createDecksTable(db)
        }
        // v5: precios de la guía de Cardmarket (el id lo rellena backfillCardmarketIds).
        if (oldVersion < 5) {
            for (col in listOf("cm_id INTEGER", "eur_low REAL", "eur_low_foil REAL", "eur_avg30 REAL", "eur_avg30_foil REAL")) {
                db.execSQL("ALTER TABLE prices ADD COLUMN $col")
            }
        }
        // v6: lista de deseos.
        if (oldVersion < 6) createWishlistTable(db)
        // v7: evolución del valor y de los precios.
        if (oldVersion < 7) createHistoryTables(db)
        // v8: legalidad por formato (la rellena updateLegality).
        if (oldVersion < 8) db.execSQL("ALTER TABLE entries ADD COLUMN legal INTEGER")
        // v9: precio de compra (y su moneda) y cartas para cambio o venta.
        if (oldVersion < 9) {
            db.execSQL("ALTER TABLE entries ADD COLUMN paid REAL")
            db.execSQL("ALTER TABLE entries ADD COLUMN paid_cur TEXT")
            db.execSQL("ALTER TABLE entries ADD COLUMN for_trade INTEGER NOT NULL DEFAULT 0")
        }
        // v10: alertas de precio (precio objetivo en la lista de deseos y registro de avisos).
        if (oldVersion < 10) addAlerts(db)
        // v11: listas de mazo (las cartas que lleva cada mazo, se tengan o no).
        if (oldVersion < 11) createDeckListTable(db)
    }

    /**
     * Cartas que se quieren: por nombre (cualquier edición vale). [card_id] es la
     * impresión con que se muestra y se calcula el precio (la más común).
     */
    private fun createWishlistTable(db: Db) {
        db.execSQL(
            """
            CREATE TABLE wishlist (
                name TEXT PRIMARY KEY,
                card_id TEXT NOT NULL,
                set_code TEXT NOT NULL,
                collector_number TEXT NOT NULL,
                quantity INTEGER NOT NULL,
                added_at INTEGER NOT NULL
            )
            """
        )
    }

    /**
     * Un registro por día: el valor de toda la colección con cada precio, y los
     * precios de cada carta (para ver qué ha subido o bajado).
     */
    private fun createHistoryTables(db: Db) {
        db.execSQL(
            """
            CREATE TABLE value_history (
                day TEXT PRIMARY KEY,        -- yyyy-MM-dd
                cards INTEGER NOT NULL,
                eur_trend REAL, eur_low REAL, eur_avg30 REAL, usd REAL
            )
            """
        )
        db.execSQL(
            """
            CREATE TABLE price_history (
                card_id TEXT NOT NULL,
                day TEXT NOT NULL,
                eur REAL, eur_foil REAL, eur_low REAL, eur_low_foil REAL,
                eur_avg30 REAL, eur_avg30_foil REAL, usd REAL, usd_foil REAL,
                PRIMARY KEY (card_id, day)
            ) WITHOUT ROWID
            """
        )
    }

    /**
     * Alertas de precio (v9): precio objetivo de cada carta de la lista de deseos (y si ya
     * se avisó, para no repetir) y el registro de los avisos dados.
     */
    private fun addAlerts(db: Db) {
        db.execSQL("ALTER TABLE wishlist ADD COLUMN target REAL")
        db.execSQL("ALTER TABLE wishlist ADD COLUMN target_cur TEXT")
        db.execSQL("ALTER TABLE wishlist ADD COLUMN target_hit INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            """
            CREATE TABLE alert_log (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                day TEXT NOT NULL,           -- yyyy-MM-dd
                kind TEXT NOT NULL,          -- TARGET, RISE, DROP
                card_id TEXT NOT NULL,
                name TEXT NOT NULL,
                before REAL,
                now REAL NOT NULL,
                currency TEXT NOT NULL
            )
            """
        )
    }

    private fun createDeckListTable(db: Db) {
        db.execSQL(
            """
            CREATE TABLE deck_list (
                deck_id INTEGER NOT NULL,
                name TEXT NOT NULL,          -- nombre de la carta (cards.name del catálogo)
                section TEXT NOT NULL,       -- COMMANDER, MAIN, SIDE
                quantity INTEGER NOT NULL,
                card_id TEXT,                -- impresión elegida (imagen y precio)
                PRIMARY KEY (deck_id, name, section)
            )
            """
        )
    }

    private fun createDecksTable(db: Db) {
        db.execSQL("CREATE TABLE decks (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL)")
    }

    // ------------------------------------------------------------------ cartas

    fun add(
        card: CardPrinting, foil: Boolean, condition: String, needsReview: Boolean,
        lang: String = "en", art: ByteArray? = null, deckId: Long? = null,
    ): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val id = insertEntry(db, card, foil, condition, needsReview, lang, art, deckId)
            seedPrice(db, card)
            db.setTransactionSuccessful()
            return id
        } finally {
            db.endTransaction()
            changed()
        }
    }

    private fun insertEntry(
        db: Db, card: CardPrinting, foil: Boolean, condition: String, needsReview: Boolean,
        lang: String, art: ByteArray?, deckId: Long?,
        paid: Double? = null, paidCurrency: String? = null, forTrade: Boolean = false,
    ): Long = db.insertOrThrow("entries", null, ContentValues().apply {
        put("card_id", card.id)
        put("name", card.name)
        put("set_code", card.setCode)
        put("collector_number", card.collectorNumber)
        put("foil", if (foil) 1 else 0)
        put("condition", condition)
        put("lang", lang)
        put("needs_review", if (needsReview) 1 else 0)
        put("added_at", nowMillis())
        put("art", art)
        put("deck_id", deckId)
        put("colors", card.colors)
        put("legal", card.legality)
        if (paid != null && paidCurrency != null) { put("paid", paid); put("paid_cur", paidCurrency) }
        put("for_trade", if (forTrade) 1 else 0)
    })

    /**
     * Guarda cartas importadas de un fichero, todo o nada. Con [replace] antes se
     * borra la colección entera (cartas y mazos). Los mazos del fichero se reutilizan
     * si ya hay uno con ese nombre y si no se crean; las cartas sin mazo van a [defaultDeck].
     * Devuelve cuántas cartas se han guardado.
     */
    fun import(items: List<CollectionImport.Item>, replace: Boolean, defaultDeck: Long? = null): Int {
        val db = writableDatabase
        db.beginTransaction()
        try {
            // Las listas de mazo no van en el fichero: se guardan y vuelven a su mazo por el nombre.
            val listDecks = if (!replace) emptyMap() else db.rawQuery(
                "SELECT DISTINCT d.id, d.name FROM decks d JOIN deck_list l ON l.deck_id = d.id", null,
            ).use { c -> buildMap { while (c.moveToNext()) put(c.getLong(0), c.getString(1)) } }
            if (replace) {
                db.delete("entries", null, null)
                db.delete("decks", null, null)
                db.execSQL("UPDATE deck_list SET deck_id = -deck_id")
            }
            val deckIds = HashMap<String, Long>()
            db.rawQuery("SELECT id, name FROM decks", null).use { c ->
                while (c.moveToNext()) {
                    val key = c.getString(1).trim().lowercase()
                    if (key !in deckIds) deckIds[key] = c.getLong(0)
                }
            }
            var count = 0
            for (item in items) {
                val deck = item.deck?.trim()?.takeIf { it.isNotEmpty() }?.let { name ->
                    deckIds.getOrPut(name.lowercase()) {
                        db.insertOrThrow("decks", null, ContentValues().apply { put("name", name) })
                    }
                } ?: defaultDeck.takeUnless { replace }
                repeat(item.quantity) {
                    insertEntry(db, item.card, item.foil, item.condition, item.needsReview, item.lang, null, deck,
                        item.paid, item.paidCurrency, item.forTrade)
                }
                seedPrice(db, item.card)
                count += item.quantity
            }
            for ((oldId, name) in listDecks) {
                val id = deckIds.getOrPut(name.trim().lowercase()) {
                    db.insertOrThrow("decks", null, ContentValues().apply { put("name", name) })
                }
                db.execSQL("UPDATE deck_list SET deck_id = ? WHERE deck_id = ?", arrayOf<Any>(id, -oldId))
            }
            db.execSQL("DELETE FROM deck_list WHERE deck_id < 0")
            db.setTransactionSuccessful()
            return count
        } finally {
            db.endTransaction()
            changed()
        }
    }

    /** Cómo está ahora una entrada (fotos de prueba: la edición corregida es la buena). */
    data class EntryNow(
        val cardId: String, val name: String, val setCode: String, val collectorNumber: String,
        val lang: String, val needsReview: Boolean,
    )

    fun entriesNow(ids: Collection<Long>): Map<Long, EntryNow> = buildMap {
        ids.chunked(500).forEach { chunk ->
            readableDatabase.rawQuery(
                "SELECT id, card_id, name, set_code, collector_number, lang, needs_review FROM entries " +
                    "WHERE id IN (${chunk.joinToString(",")})", null
            ).use { c ->
                while (c.moveToNext()) {
                    put(c.getLong(0), EntryNow(c.getString(1), c.getString(2), c.getString(3), c.getString(4),
                        c.getString(5), c.getInt(6) != 0))
                }
            }
        }
    }

    /**
     * Borra todas las copias de estas filas. Devuelve lo borrado, tal cual, para
     * poder deshacerlo con [restore].
     */
    fun deleteGroups(groups: Collection<CollectionGroup>): List<ContentValues> {
        val db = writableDatabase
        val deleted = ArrayList<ContentValues>()
        db.beginTransaction()
        try {
            for (g in groups) {
                db.query("entries", null, GROUP_WHERE, g.whereArgs(), null, null, null).use { c ->
                    while (c.moveToNext()) deleted.add(c.rowValues())
                }
                db.delete("entries", GROUP_WHERE, g.whereArgs())
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
        return deleted
    }

    /** Vuelve a poner lo que borró [deleteGroups] (con los mismos ids: las fotos de prueba siguen enlazadas). */
    fun restore(rows: List<ContentValues>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            rows.forEach { db.insertWithOnConflict("entries", null, it, Db.CONFLICT_IGNORE) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
    }

    /** Mueve todas las copias de estas filas a un mazo (o las saca del suyo). */
    fun moveGroupsToDeck(groups: Collection<CollectionGroup>, deckId: Long?) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val values = ContentValues().apply { if (deckId == null) putNull("deck_id") else put("deck_id", deckId) }
            groups.forEach { db.update("entries", values, GROUP_WHERE, it.whereArgs()) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
    }

    fun delete(entryId: Long) {
        writableDatabase.delete("entries", "id = ?", arrayOf(entryId.toString()))
        changed()
    }

    /** Cambia la impresión de todas las entradas de un grupo y las da por revisadas. */
    fun reassign(group: CollectionGroup, card: CardPrinting) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.update("entries", printingValues(card), GROUP_WHERE, group.whereArgs())
            seedPrice(db, card)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
    }

    /** Lo mismo con una sola copia (la recién escaneada). */
    fun reassignEntry(entryId: Long, card: CardPrinting) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.update("entries", printingValues(card), "id = ?", arrayOf(entryId.toString()))
            seedPrice(db, card)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
    }

    private fun printingValues(card: CardPrinting) = ContentValues().apply {
        put("card_id", card.id)
        put("name", card.name)
        put("set_code", card.setCode)
        put("collector_number", card.collectorNumber)
        put("colors", card.colors)
        put("legal", card.legality)
        put("needs_review", 0)
    }

    /** Da por buena la edición sugerida de una copia. */
    fun confirmEntry(entryId: Long) {
        writableDatabase.update("entries", ContentValues().apply { put("needs_review", 0) }, "id = ?", arrayOf(entryId.toString()))
        changed()
    }

    /** Cambia el idioma de una copia. */
    fun setEntryLanguage(entryId: Long, lang: String) {
        writableDatabase.update("entries", ContentValues().apply { put("lang", lang) }, "id = ?", arrayOf(entryId.toString()))
        changed()
    }

    /** Da por buena la edición sugerida de un grupo. */
    fun confirm(group: CollectionGroup) {
        writableDatabase.update("entries", ContentValues().apply { put("needs_review", 0) }, GROUP_WHERE, group.whereArgs())
        changed()
    }

    /** Cambia el estado (NM, EX...) de todas las entradas de un grupo. */
    fun setCondition(group: CollectionGroup, condition: String) {
        writableDatabase.update("entries", ContentValues().apply { put("condition", condition) }, GROUP_WHERE, group.whereArgs())
        changed()
    }

    /** Marca o desmarca como foil todas las entradas de un grupo. */
    fun setFoil(group: CollectionGroup, foil: Boolean) {
        writableDatabase.update("entries", ContentValues().apply { put("foil", if (foil) 1 else 0) }, GROUP_WHERE, group.whereArgs())
        changed()
    }

    /** Lo que se cambia a unas copias ([editCopies]); null = se deja como está. */
    data class CopyChange(
        val condition: String? = null,
        val lang: String? = null,
        val foil: Boolean? = null,
        /** Con [moveDeck], el mazo nuevo (null = ninguno). */
        val deckId: Long? = null,
        val moveDeck: Boolean = false,
        /** Dar por buena la edición sugerida. */
        val confirm: Boolean = false,
        /** Marcar (o desmarcar) para cambio o venta. */
        val forTrade: Boolean? = null,
        /** Con [setPaid], el precio de compra por copia en [paidCurrency] (null = quitarlo). */
        val paid: Double? = null,
        val paidCurrency: String? = null,
        val setPaid: Boolean = false,
    )

    /**
     * Cambia [count] copias de un grupo (las últimas escaneadas), o las de [chosen] si se
     * eligieron (por su foto). Pasan a formar su propio grupo, o se juntan con el que ya tenga
     * esos datos; el resto se queda como estaba.
     */
    fun editCopies(group: CollectionGroup, count: Int, change: CopyChange, chosen: Collection<Long> = emptyList()) {
        val values = ContentValues().apply {
            change.condition?.let { put("condition", it) }
            change.lang?.let { put("lang", it) }
            change.foil?.let { put("foil", if (it) 1 else 0) }
            if (change.moveDeck) { if (change.deckId == null) putNull("deck_id") else put("deck_id", change.deckId) }
            if (change.confirm) put("needs_review", 0)
            change.forTrade?.let { put("for_trade", if (it) 1 else 0) }
            if (change.setPaid) {
                if (change.paid == null || change.paidCurrency == null) { putNull("paid"); putNull("paid_cur") }
                else { put("paid", change.paid); put("paid_cur", change.paidCurrency) }
            }
        }
        updateCopies(group, count, values, chosen)
    }

    /** Cambia la impresión de [count] copias de un grupo y las da por revisadas. */
    fun reassignCopies(group: CollectionGroup, count: Int, card: CardPrinting, lang: String? = null, chosen: Collection<Long> = emptyList()) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            updateCopies(group, count, printingValues(card).apply { lang?.let { put("lang", it) } }, chosen, notify = false)
            seedPrice(db, card)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
    }

    /** Borra [count] copias de un grupo; devuelve lo borrado para deshacerlo con [restore]. */
    fun deleteCopies(group: CollectionGroup, count: Int, chosen: Collection<Long> = emptyList()): List<ContentValues> {
        val ids = copyIds(group, count, chosen)
        if (ids.isEmpty()) return emptyList()
        val where = "id IN (${ids.joinToString(",")})"
        val db = writableDatabase
        val deleted = ArrayList<ContentValues>()
        db.beginTransaction()
        try {
            db.query("entries", null, where, null, null, null, null).use { c ->
                while (c.moveToNext()) deleted.add(c.rowValues())
            }
            db.delete("entries", where, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
        return deleted
    }

    /** Cambia el estado de todas las copias de varios grupos (selección múltiple). */
    fun setConditionMany(groups: Collection<CollectionGroup>, condition: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val values = ContentValues().apply { put("condition", condition) }
            groups.forEach { db.update("entries", values, GROUP_WHERE, it.whereArgs()) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
    }

    /** Marca o desmarca para cambio o venta todas las copias de varios grupos (selección múltiple). */
    fun setForTradeMany(groups: Collection<CollectionGroup>, forTrade: Boolean) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val values = ContentValues().apply { put("for_trade", if (forTrade) 1 else 0) }
            groups.forEach { db.update("entries", values, GROUP_WHERE, it.whereArgs()) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
    }

    /** Cambia el estado de una copia (la recién escaneada). */
    fun setEntryCondition(entryId: Long, condition: String) {
        writableDatabase.update("entries", ContentValues().apply { put("condition", condition) }, "id = ?", arrayOf(entryId.toString()))
        changed()
    }

    private fun updateCopies(group: CollectionGroup, count: Int, values: ContentValues, chosen: Collection<Long>, notify: Boolean = true) {
        val ids = copyIds(group, count, chosen)
        if (ids.isEmpty() || values.size() == 0) return
        writableDatabase.update("entries", values, "id IN (${ids.joinToString(",")})", null)
        if (notify) changed()
    }

    /** Las [count] copias más recientes de un grupo, o las de [chosen] que sigan en él. */
    fun copyIds(group: CollectionGroup, count: Int, chosen: Collection<Long> = emptyList()): List<Long> =
        readableDatabase.rawQuery(
            if (chosen.isEmpty()) "SELECT id FROM entries WHERE $GROUP_WHERE ORDER BY id DESC LIMIT $count"
            else "SELECT id FROM entries WHERE $GROUP_WHERE AND id IN (${chosen.joinToString(",")})",
            group.whereArgs(),
        ).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0)) }
        }

    /** Edición -> impresión -> copias que tienes (para completar ediciones). */
    fun ownedCopiesBySet(): Map<String, Map<String, Int>> =
        readableDatabase.rawQuery("SELECT set_code, card_id, COUNT(*) FROM entries GROUP BY set_code, card_id", null).use { c ->
            val out = HashMap<String, HashMap<String, Int>>()
            while (c.moveToNext()) out.getOrPut(c.getString(0)) { HashMap() }[c.getString(1)] = c.getInt(2)
            out
        }

    /** Copias de una carta en la colección, contando todas sus ediciones. */
    fun copiesOf(name: String): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM entries WHERE name = ?", arrayOf(name)).use { c ->
            c.moveToFirst(); c.getInt(0)
        }

    /** Todos los precios guardados de una impresión (null si aún no hay). */
    fun storedPrices(cardId: String): StoredPrices? =
        readableDatabase.rawQuery(
            "SELECT eur, eur_foil, eur_low, eur_low_foil, eur_avg30, eur_avg30_foil, usd, usd_foil, updated_at " +
                "FROM prices WHERE card_id = ?", arrayOf(cardId)
        ).use { c ->
            if (!c.moveToFirst()) return null
            fun d(i: Int) = if (c.isNull(i)) null else c.getDouble(i)
            StoredPrices(d(0), d(1), d(2), d(3), d(4), d(5), d(6), d(7), c.getLong(8))
        }

    data class StoredPrices(
        val eur: Double?, val eurFoil: Double?,
        val eurLow: Double?, val eurLowFoil: Double?,
        val eurAvg30: Double?, val eurAvg30Foil: Double?,
        val usd: Double?, val usdFoil: Double?,
        /** 0 = precio del catálogo (sin actualizar todavía). */
        val updatedAt: Long,
    )

    /** Cambia el idioma de todas las entradas de un grupo. */
    fun setLanguage(group: CollectionGroup, lang: String) {
        writableDatabase.update("entries", ContentValues().apply { put("lang", lang) }, GROUP_WHERE, group.whereArgs())
        changed()
    }

    /** Mueve [count] copias de un grupo (las últimas escaneadas) a un mazo, o a ninguno si [deckId] es null. */
    fun moveToDeck(group: CollectionGroup, deckId: Long?, count: Int) {
        writableDatabase.execSQL(
            "UPDATE entries SET deck_id = ? WHERE id IN (SELECT id FROM entries WHERE $GROUP_WHERE ORDER BY id DESC LIMIT ?)",
            arrayOf<Any?>(deckId, *group.whereArgs(), count),
        )
        changed()
    }

    /** Las copias (entradas) de una fila. */
    fun entryIds(group: CollectionGroup): List<Long> =
        readableDatabase.rawQuery("SELECT id FROM entries WHERE $GROUP_WHERE", group.whereArgs()).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0)) }
        }

    /** Todas las copias, para saber qué fotos siguen teniendo carta. */
    fun allEntryIds(): Set<Long> =
        readableDatabase.rawQuery("SELECT id FROM entries", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getLong(0)) }
        }


    fun entryKeys(): List<EntryKey> =
        readableDatabase.rawQuery("SELECT id, card_id, foil, condition, lang, deck_id, needs_review, for_trade FROM entries", null).use { c ->
            buildList {
                while (c.moveToNext()) add(EntryKey(c.getLong(0), c.getString(1), c.getInt(2) != 0, c.getString(3),
                    c.getString(4), if (c.isNull(5)) null else c.getLong(5), c.getInt(6) != 0, c.getInt(7) != 0))
            }
        }

    private fun CollectionGroup.whereArgs() = arrayOf(
        cardId, if (foil) "1" else "0", condition, lang, if (needsReview) "1" else "0", (deckId ?: NO_DECK).toString(),
        if (forTrade) "1" else "0",
    )

    /**
     * Rellena los colores de las cartas escaneadas antes de que se guardaran
     * (versión 3 o anterior). [colorsOf] los busca en el catálogo.
     */
    fun backfillColors(colorsOf: (cardId: String) -> String?) {
        val ids = readableDatabase.rawQuery("SELECT DISTINCT card_id FROM entries WHERE colors IS NULL", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
        if (ids.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (id in ids) {
                val colors = colorsOf(id) ?: continue
                db.update("entries", ContentValues().apply { put("colors", colors) }, "card_id = ? AND colors IS NULL", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
    }

    /**
     * Pone al día la legalidad de las cartas guardadas: las prohibiciones cambian y
     * el catálogo nuevo llega con cada versión de la app. [legalityOf] la busca en el catálogo.
     */
    fun updateLegality(legalityOf: (name: String) -> Int?) {
        val names = readableDatabase.rawQuery("SELECT DISTINCT name, legal FROM entries", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0) to if (c.isNull(1)) null else c.getInt(1)) }
        }
        val changes = names.mapNotNull { (name, old) -> legalityOf(name)?.takeIf { it != old }?.let { name to it } }
        if (changes.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((name, bits) in changes) {
                db.update("entries", ContentValues().apply { put("legal", bits) }, "name = ?", arrayOf(name))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
    }

    /**
     * Para cada formato, cuántas cartas de las que se ven (un mazo, normalmente) no se
     * pueden jugar en él: prohibidas, no legales, restringidas con más de una copia o con
     * más copias de las que admite (cuatro; en Commander, una). Vacío si no hay cartas.
     */
    fun formatProblems(filter: CollectionFilter): Map<String, Int> {
        val (where, args) = filterSql(filter.copy(format = null))
        val rows = readableDatabase.rawQuery(
            "SELECT e.name, COALESCE(e.legal, 0), COUNT(*) FROM entries e WHERE $where GROUP BY e.name", args
        ).use { c -> buildList { while (c.moveToNext()) add(Triple(c.getString(0), c.getInt(1), c.getInt(2))) } }
        // Un mazo vacío no es "legal en todo": sin cartas no se dice nada.
        if (rows.isEmpty()) return emptyMap()
        return Legality.FORMATS.associateWith { f ->
            rows.sumOf { (name, bits, n) ->
                when (Legality.status(bits, f)) {
                    // Las copias de más también impiden jugarlo (en Commander, una de cada).
                    Legality.Status.LEGAL -> maxOf(0, n - DeckCheck.maxCopies(name, f))
                    Legality.Status.RESTRICTED -> n - 1
                    else -> n
                }
            }
        }
    }

    // ------------------------------------------------------------------ mazos

    fun decks(): List<Deck> =
        readableDatabase.rawQuery(
            "SELECT d.id, d.name, COUNT(e.id) FROM decks d LEFT JOIN entries e ON e.deck_id = d.id " +
                "GROUP BY d.id ORDER BY d.name COLLATE NOCASE", null
        ).use { c -> buildList { while (c.moveToNext()) add(Deck(c.getLong(0), c.getString(1), c.getInt(2))) } }

    /** Crea el mazo; si ya hay uno que se llama igual, el nuevo se queda «Nombre (2)», «(3)»… */
    fun createDeck(name: String): Long =
        writableDatabase.insertOrThrow("decks", null, ContentValues().apply { put("name", uniqueDeckName(name, null)) }).also { changed() }

    fun renameDeck(id: Long, name: String) {
        writableDatabase.update("decks", ContentValues().apply { put("name", uniqueDeckName(name, id)) }, "id = ?", arrayOf(id.toString()))
        changed()
    }

    fun deckName(id: Long): String? = decks().firstOrNull { it.id == id }?.name

    private fun uniqueDeckName(name: String, except: Long?): String {
        val taken = decks().filter { it.id != except }.map { it.name.lowercase() }.toSet()
        val base = name.trim()
        return generateSequence(1) { it + 1 }.map { n -> if (n == 1) base else "$base ($n)" }.first { it.lowercase() !in taken }
    }

    /** Borra el mazo; sus cartas no se borran, vuelven a la colección sin mazo. */
    fun deleteDeck(id: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("UPDATE entries SET deck_id = NULL WHERE deck_id = ?", arrayOf<Any>(id))
            db.delete("deck_list", "deck_id = ?", arrayOf(id.toString()))
            db.delete("decks", "id = ?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
    }

    // ------------------------------------------------------------------ listas de mazo

    fun deckList(deckId: Long): List<DeckList.Entry> =
        readableDatabase.rawQuery(
            "SELECT name, section, quantity, card_id FROM deck_list WHERE deck_id = ? ORDER BY name COLLATE NOCASE",
            arrayOf(deckId.toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val section = runCatching { DeckList.Section.valueOf(c.getString(1)) }.getOrDefault(DeckList.Section.MAIN)
                    add(DeckList.Entry(c.getString(0), section, c.getInt(2), if (c.isNull(3)) null else c.getString(3)))
                }
            }
        }

    /** Mazos con lista y sus cartas (principal y comandante). */
    fun deckListSizes(): Map<Long, Int> =
        readableDatabase.rawQuery(
            "SELECT deck_id, SUM(quantity) FROM deck_list WHERE section != 'SIDE' GROUP BY deck_id", null,
        ).use { c -> buildMap { while (c.moveToNext()) put(c.getLong(0), c.getInt(1)) } }

    /** Sustituye toda la lista del mazo. */
    fun setDeckList(deckId: Long, entries: List<DeckList.Entry>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("deck_list", "deck_id = ?", arrayOf(deckId.toString()))
            entries.filter { it.quantity > 0 }.groupBy { it.name to it.section }.forEach { (_, same) ->
                db.insertOrThrow("deck_list", null, deckListValues(deckId, same.first().copy(quantity = same.sumOf { it.quantity })))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
    }

    /** Cambia o añade una línea; con cantidad 0 la quita. */
    fun setDeckListLine(deckId: Long, entry: DeckList.Entry) {
        val db = writableDatabase
        if (entry.quantity <= 0) {
            db.delete("deck_list", "deck_id = ? AND name = ? AND section = ?", arrayOf(deckId.toString(), entry.name, entry.section.name))
        } else {
            db.insertWithOnConflict("deck_list", null, deckListValues(deckId, entry), Db.CONFLICT_REPLACE)
        }
        changed()
    }

    private fun deckListValues(deckId: Long, e: DeckList.Entry) = ContentValues().apply {
        put("deck_id", deckId); put("name", e.name); put("section", e.section.name); put("quantity", e.quantity)
        if (e.cardId != null) put("card_id", e.cardId) else putNull("card_id")
    }

    /** Copias de cada carta que están en el mazo [deckId] (por nombre). */
    fun ownedInDeck(deckId: Long): Map<String, Int> =
        readableDatabase.rawQuery("SELECT name, COUNT(*) FROM entries WHERE deck_id = ? GROUP BY name", arrayOf(deckId.toString()))
            .use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getInt(1)) } }

    /** Las cartas que hay ahora en el mazo, como lista (todas en el principal), con la impresión más repetida. */
    fun deckContentsAsList(deckId: Long): List<DeckList.Entry> =
        readableDatabase.rawQuery(
            "SELECT name, COUNT(*), card_id FROM entries WHERE deck_id = ? GROUP BY name, card_id ORDER BY COUNT(*) DESC",
            arrayOf(deckId.toString()),
        ).use { c ->
            val out = LinkedHashMap<String, DeckList.Entry>()
            while (c.moveToNext()) {
                val name = c.getString(0)
                val prev = out[name]
                out[name] = prev?.copy(quantity = prev.quantity + c.getInt(1))
                    ?: DeckList.Entry(name, DeckList.Section.MAIN, c.getInt(1), c.getString(2))
            }
            out.values.toList()
        }

    // ------------------------------------------------------------------ sincronización

    /** Las filas de una tabla, con los nombres de sus columnas. */
    class TableDump(val columns: List<String>, val rows: List<List<Any?>>)

    /** Copia de las tablas que se sincronizan ([SYNC_TABLES]). */
    fun dumpTables(): Map<String, TableDump> = SYNC_TABLES.associateWith { table ->
        readableDatabase.rawQuery("SELECT * FROM $table", null).use { c ->
            val rows = ArrayList<List<Any?>>(c.count)
            while (c.moveToNext()) rows += c.rowValues().let { v -> c.columnNames.map { v.get(it) } }
            TableDump(c.columnNames, rows)
        }
    }

    /** ¿No hay nada que perder (ni cartas, ni mazos, ni deseos, ni listas)? */
    fun isEmpty(): Boolean = listOf("entries", "decks", "wishlist", "deck_list").all { t ->
        readableDatabase.rawQuery("SELECT COUNT(*) FROM $t", null).use { c -> c.moveToNext(); c.getInt(0) == 0 }
    }

    /**
     * Sustituye las tablas sincronizadas por [tables] (de otro móvil), todo o nada. Las
     * columnas que esta versión no conoce se ignoran. A las cartas nuevas se les pone el
     * precio del catálogo ([printing]) hasta la próxima actualización.
     * Devuelve las copias (id → carta) de antes y de después, para conservar las fotos.
     */
    fun replaceTables(tables: Map<String, TableDump>, printing: (String) -> CardPrinting?): Pair<Map<Long, String>, Map<Long, String>> {
        val db = writableDatabase
        fun copies() = db.rawQuery("SELECT id, card_id FROM entries", null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getLong(0), c.getString(1)) }
        }
        val before = copies()
        db.beginTransaction()
        try {
            for (table in SYNC_TABLES) {
                val known = db.rawQuery("PRAGMA table_info($table)", null).use { c ->
                    buildSet { while (c.moveToNext()) add(c.getString(1)) }
                }
                db.delete(table, null, null)
                val dump = tables[table] ?: continue
                val use = dump.columns.withIndex().filter { it.value in known }
                for (row in dump.rows) {
                    db.insertOrThrow(table, null, ContentValues().apply { use.forEach { (i, col) -> put(col, row.getOrNull(i)) } })
                }
            }
            val cards = db.rawQuery("SELECT card_id FROM entries UNION SELECT card_id FROM wishlist", null).use { c ->
                buildList { while (c.moveToNext()) add(c.getString(0)) }
            }
            for (id in cards) printing(id)?.let { seedPrice(db, it) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
        return before to copies()
    }

    // ------------------------------------------------------------------ precios

    /** Rellena el producto de Cardmarket de las cartas guardadas antes de la versión 5. */
    fun backfillCardmarketIds(idOf: (cardId: String) -> Int?) {
        val ids = readableDatabase.rawQuery("SELECT card_id FROM prices WHERE cm_id IS NULL", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
        if (ids.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (id in ids) {
                val cm = idOf(id) ?: continue
                db.update("prices", ContentValues().apply { put("cm_id", cm) }, "card_id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Productos de Cardmarket de las cartas de la colección. */
    fun cardmarketIds(): Set<Int> =
        readableDatabase.rawQuery(
            "SELECT DISTINCT cm_id FROM prices WHERE cm_id IS NOT NULL AND " +
                "card_id IN (SELECT card_id FROM entries UNION SELECT card_id FROM wishlist)", null
        ).use { c -> buildSet { while (c.moveToNext()) add(c.getInt(0)) } }

    /** Guarda los precios de la guía de Cardmarket (por producto). */
    fun updateCardmarketPrices(prices: Map<Int, CardmarketGuide>) {
        val db = writableDatabase
        val now = nowMillis()
        db.beginTransaction()
        try {
            for ((cm, g) in prices) {
                db.update("prices", ContentValues().apply {
                    // La tendencia es la misma que da Scryfall, pero de hoy.
                    g.trend?.let { put("eur", it) }
                    g.trendFoil?.let { put("eur_foil", it) }
                    put("eur_low", g.low); put("eur_low_foil", g.lowFoil)
                    put("eur_avg30", g.avg30); put("eur_avg30_foil", g.avg30Foil)
                    put("updated_at", now)
                }, "cm_id = ?", arrayOf(cm.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
    }

    /** Marca como al día las cartas sin producto de Cardmarket (no hay de dónde sacar su precio en euros). */
    fun touchPricesWithoutCardmarket() {
        writableDatabase.execSQL(
            "UPDATE prices SET updated_at = ? WHERE cm_id IS NULL AND " +
                "card_id IN (SELECT card_id FROM entries UNION SELECT card_id FROM wishlist)",
            arrayOf(nowMillis()),
        )
    }

    /** Impresiones cuyos precios hay que actualizar: las de la colección y las de la lista de deseos. */
    fun distinctCardIds(): List<String> =
        readableDatabase.rawQuery("SELECT card_id FROM entries UNION SELECT card_id FROM wishlist", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }

    // ------------------------------------------------------------------ evolución

    /** Guarda (o actualiza) el valor de hoy de toda la colección, con cada precio. */
    fun recordValue(day: String) {
        val trend = summary(Currency.EUR)
        val values = ContentValues().apply {
            put("day", day)
            put("cards", trend.cards)
            put("eur_trend", trend.total)
            put("eur_low", summary(Currency.EUR, kind = PriceKind.LOW).total)
            put("eur_avg30", summary(Currency.EUR, kind = PriceKind.AVG30).total)
            put("usd", summary(Currency.USD).total)
        }
        writableDatabase.insertWithOnConflict("value_history", null, values, Db.CONFLICT_REPLACE)
    }

    /** Copia los precios actuales de cada carta como los de [day]. */
    fun recordPrices(day: String) {
        writableDatabase.execSQL(
            "INSERT OR REPLACE INTO price_history SELECT card_id, ?, eur, eur_foil, eur_low, eur_low_foil, " +
                "eur_avg30, eur_avg30_foil, usd, usd_foil FROM prices WHERE updated_at > 0",
            arrayOf(day),
        )
    }

    data class ValuePoint(val day: String, val cards: Int, val value: Double)

    /** Valor de cada mazo (null = las cartas sin mazo), de más a menos. */
    fun valueByDeck(currency: Currency, kind: PriceKind = PriceKind.TREND): List<Pair<Long?, Double>> =
        readableDatabase.rawQuery(
            "SELECT e.deck_id, COALESCE(SUM(${valueExpr(currency, kind)}), 0) AS v " +
                "FROM entries e LEFT JOIN prices p ON p.card_id = e.card_id GROUP BY e.deck_id ORDER BY v DESC", null
        ).use { c -> buildList { while (c.moveToNext()) add((if (c.isNull(0)) null else c.getLong(0)) to c.getDouble(1)) } }

    /** Valor de la colección día a día desde [since] (yyyy-MM-dd; null = desde el principio). */
    fun valueHistory(currency: Currency, kind: PriceKind, since: String? = null): List<ValuePoint> {
        val col = historyColumn(currency, kind, "")
        return readableDatabase.rawQuery(
            "SELECT day, cards, $col FROM value_history WHERE day >= ? AND $col IS NOT NULL ORDER BY day",
            arrayOf(since ?: ""),
        ).use { c -> buildList { while (c.moveToNext()) add(ValuePoint(c.getString(0), c.getInt(1), c.getDouble(2))) } }
    }

    /** Cambio de precio de una carta de la colección entre dos días (por copia y por todas las que se tienen). */
    data class Mover(
        val cardId: String, val name: String, val setCode: String, val foil: Boolean, val quantity: Int,
        val before: Double, val now: Double,
    ) {
        val change get() = now - before
        val smallImageUrl get() = "https://cards.scryfall.io/small/front/${cardId[0]}/${cardId[1]}/$cardId.jpg"
    }

    /**
     * Cartas cuyo precio más ha cambiado desde [since]: se compara el precio actual
     * con el guardado el primer día desde entonces que tenga datos.
     */
    fun movers(currency: Currency, kind: PriceKind, since: String): List<Mover> {
        val now = historyColumn(currency, kind, "p.", foilAware = true)
        val before = historyColumn(currency, kind, "h.", foilAware = true)
        return readableDatabase.rawQuery(
            """
            SELECT e.card_id, e.name, e.set_code, e.foil, COUNT(*), $before, $now
            FROM entries e
            JOIN prices p ON p.card_id = e.card_id
            JOIN price_history h ON h.card_id = e.card_id AND h.day = (
                SELECT MIN(day) FROM price_history WHERE card_id = e.card_id AND day >= ?)
            GROUP BY e.card_id, e.foil
            """,
            arrayOf(since),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    if (c.isNull(5) || c.isNull(6)) continue
                    add(Mover(c.getString(0), c.getString(1), c.getString(2), c.getInt(3) != 0, c.getInt(4),
                        c.getDouble(5), c.getDouble(6)))
                }
            }
        }.filter { it.change != 0.0 }
    }

    /** Columna del precio elegido en value_history ([prefix] vacío) o en prices/price_history. */
    private fun historyColumn(currency: Currency, kind: PriceKind, prefix: String, foilAware: Boolean = false): String {
        if (!foilAware) {
            return when {
                currency == Currency.USD -> "usd"
                kind == PriceKind.LOW -> "eur_low"
                kind == PriceKind.AVG30 -> "eur_avg30"
                else -> "eur_trend"
            }
        }
        val base = when {
            currency == Currency.USD -> "usd"
            kind == PriceKind.LOW -> "eur_low"
            kind == PriceKind.AVG30 -> "eur_avg30"
            else -> "eur"
        }
        return "CASE WHEN e.foil = 1 THEN COALESCE($prefix${base}_foil, $prefix$base) ELSE COALESCE($prefix$base, $prefix${base}_foil) END"
    }

    // ------------------------------------------------------------------ lista de deseos

    data class Wish(
        val name: String,
        val cardId: String,
        val setCode: String,
        val collectorNumber: String,
        val quantity: Int,
        val unitPrice: Double?,
        /** Avisar cuando cueste esto o menos (en la moneda que se ve); null = sin aviso. */
        val target: Double? = null,
        /** Ya se avisó de que ha llegado al precio objetivo (no se repite hasta que vuelva a subir). */
        val targetHit: Boolean = false,
    ) {
        val smallImageUrl get() = "https://cards.scryfall.io/small/front/${cardId[0]}/${cardId[1]}/$cardId.jpg"
    }

    fun wishlist(currency: Currency, kind: PriceKind = PriceKind.TREND): List<Wish> {
        // Mismo precio que una copia normal (no foil) en la colección.
        val price = priceExpr(currency, kind).replace("e.foil", "0")
        return readableDatabase.rawQuery(
            "SELECT w.name, w.card_id, w.set_code, w.collector_number, w.quantity, $price, " +
                "CASE WHEN w.target_cur = '${currency.name}' THEN w.target END, w.target_hit " +
                "FROM wishlist w LEFT JOIN prices p ON p.card_id = w.card_id ORDER BY w.name COLLATE NOCASE", null
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(Wish(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getInt(4),
                    if (c.isNull(5)) null else c.getDouble(5), if (c.isNull(6)) null else c.getDouble(6), c.getInt(7) != 0))
            }
        }
    }

    /** Precio objetivo de una carta de la lista de deseos (null = quitar el aviso). */
    fun setWishTarget(name: String, target: Double?, currency: Currency) {
        writableDatabase.update("wishlist", ContentValues().apply {
            if (target == null) { putNull("target"); putNull("target_cur") } else { put("target", target); put("target_cur", currency.name) }
            put("target_hit", 0)
        }, "name = ?", arrayOf(name))
        changed()
    }

    /** Marca si ya se avisó del precio objetivo de una carta. */
    fun setWishTargetHit(name: String, hit: Boolean) {
        writableDatabase.update("wishlist", ContentValues().apply { put("target_hit", if (hit) 1 else 0) }, "name = ?", arrayOf(name))
    }

    /** ¿Hay alguna carta de la lista de deseos con precio objetivo? */
    fun hasWishTargets(): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM wishlist WHERE target IS NOT NULL LIMIT 1", null).use { it.moveToFirst() }

    /** Un aviso de precio dado. */
    data class AlertEntry(
        val day: String, val kind: String, val cardId: String, val name: String,
        val before: Double?, val now: Double, val currency: Currency,
    )

    fun logAlert(a: AlertEntry) {
        writableDatabase.insertOrThrow("alert_log", null, ContentValues().apply {
            put("day", a.day); put("kind", a.kind); put("card_id", a.cardId); put("name", a.name)
            put("before", a.before); put("now", a.now); put("currency", a.currency.name)
        })
        changed()
    }

    /** Avisos desde [since] ("2026-12-01"), los más recientes primero. */
    fun alertsSince(since: String): List<AlertEntry> =
        readableDatabase.rawQuery(
            "SELECT day, kind, card_id, name, before, now, currency FROM alert_log WHERE day >= ? ORDER BY id DESC LIMIT 50",
            arrayOf(since),
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(AlertEntry(c.getString(0), c.getString(1), c.getString(2), c.getString(3),
                    if (c.isNull(4)) null else c.getDouble(4), c.getDouble(5),
                    runCatching { Currency.valueOf(c.getString(6)) }.getOrDefault(Currency.EUR)))
            }
        }

    /**
     * Quiere tener al menos [quantity] copias más de la carta: si ya estaba en la lista
     * se queda la cantidad mayor (comprobar el mismo mazo dos veces no la duplica).
     */
    fun addWish(card: CardPrinting, quantity: Int) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val current = db.rawQuery("SELECT quantity FROM wishlist WHERE name = ?", arrayOf(card.name)).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
            db.insertWithOnConflict("wishlist", null, ContentValues().apply {
                put("name", card.name)
                put("card_id", card.id)
                put("set_code", card.setCode)
                put("collector_number", card.collectorNumber)
                put("quantity", maxOf(current, quantity))
                put("added_at", nowMillis())
            }, Db.CONFLICT_REPLACE)
            seedPrice(db, card)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
    }

    fun setWishQuantity(name: String, quantity: Int) {
        if (quantity <= 0) {
            writableDatabase.delete("wishlist", "name = ?", arrayOf(name))
        } else {
            writableDatabase.update("wishlist", ContentValues().apply { put("quantity", quantity) }, "name = ?", arrayOf(name))
        }
        changed()
    }

    /** Se ha conseguido una copia: resta una de la lista. Devuelve si la carta estaba en ella. */
    fun fulfillWish(name: String): Boolean {
        val db = writableDatabase
        val left = db.rawQuery("SELECT quantity FROM wishlist WHERE name = ?", arrayOf(name)).use { c ->
            if (c.moveToFirst()) c.getInt(0) else return false
        }
        setWishQuantity(name, left - 1)
        return true
    }

    /** Deshacer [fulfillWish]: vuelve a sumar una copia (o a añadir la carta). */
    fun unfulfillWish(card: CardPrinting) {
        val current = readableDatabase.rawQuery("SELECT quantity FROM wishlist WHERE name = ?", arrayOf(card.name)).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
        addWish(card, current + 1)
    }

    /** Copias de cada carta (por nombre) en la colección. */
    fun ownedByName(): Map<String, Int> =
        readableDatabase.rawQuery("SELECT name, COUNT(*) FROM entries GROUP BY name", null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getInt(1)) }
        }

    fun updatePrices(prices: Map<String, Prices>) {
        val db = writableDatabase
        val now = nowMillis()
        db.beginTransaction()
        try {
            for ((id, p) in prices) {
                // REPLACE borraría el id y los precios de Cardmarket de la fila.
                if (db.update("prices", p.toUpdateValues(now), "card_id = ?", arrayOf(id)) == 0) {
                    db.insert("prices", null, p.toValues(id, now))
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            changed()
        }
    }

    /** Fecha (ms) del precio más antiguo de la colección, o null si está vacía. */
    fun oldestPriceUpdate(): Long? =
        readableDatabase.rawQuery(
            "SELECT MIN(p.updated_at) FROM prices p WHERE p.card_id IN (SELECT card_id FROM entries)", null
        ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }

    // ------------------------------------------------------------------ consultas

    /** Totales de la parte de la colección que se está viendo. */
    fun summary(currency: Currency, filter: CollectionFilter = CollectionFilter(), kind: PriceKind = PriceKind.TREND): Summary {
        val (where, args) = filterSql(filter)
        val value = valueExpr(currency, kind)
        val hasPaid = "e.paid IS NOT NULL AND e.paid_cur = '${currency.name}'"
        return readableDatabase.rawQuery(
            "SELECT COUNT(*), COALESCE(SUM($value), 0), COALESCE(SUM(e.needs_review), 0), " +
                "COUNT(CASE WHEN $hasPaid THEN 1 END), COALESCE(SUM(CASE WHEN $hasPaid THEN e.paid END), 0), " +
                "COALESCE(SUM(CASE WHEN $hasPaid THEN $value END), 0), COALESCE(SUM(e.for_trade), 0) " +
                "FROM entries e LEFT JOIN prices p ON p.card_id = e.card_id WHERE $where", args
        ).use { c ->
            c.moveToFirst()
            Summary(c.getInt(0), c.getDouble(1), c.getInt(2), c.getInt(3), c.getDouble(4), c.getDouble(5), c.getInt(6))
        }
    }

    /**
     * Filas de la colección: copias de la misma impresión, acabado, estado, idioma
     * y mazo. Las pendientes de revisar van en filas aparte de las confirmadas, para
     * que una copia nueva sin revisar no vuelva a marcar las que ya se revisaron.
     */
    fun groups(
        currency: Currency, filter: CollectionFilter = CollectionFilter(), sort: Sort = Sort.RECENT,
        kind: PriceKind = PriceKind.TREND,
    ): List<CollectionGroup> {
        val price = valueExpr(currency, kind)
        val order = when (sort) {
            Sort.RECENT -> "e.needs_review DESC, MAX(e.id) DESC"
            Sort.VALUE -> "COUNT(*) * COALESCE($price, 0) DESC"
            Sort.NAME -> "e.name COLLATE NOCASE, e.set_code"
        }
        val (where, args) = filterSql(filter)
        val hasPaid = "e.paid IS NOT NULL AND e.paid_cur = '${currency.name}'"
        // Con un único agregado MAX(), SQLite toma el resto de columnas de esa fila:
        // la miniatura es la del último escaneo.
        return readableDatabase.rawQuery(
            """
            SELECT e.card_id, e.name, e.set_code, e.collector_number, e.foil, e.condition,
                   COUNT(*), e.needs_review, $price, MAX(e.id), e.lang, e.art, e.deck_id, e.colors, e.for_trade,
                   SUM(CASE WHEN $hasPaid THEN e.paid END), COUNT(CASE WHEN $hasPaid THEN 1 END)
            FROM entries e LEFT JOIN prices p ON p.card_id = e.card_id
            WHERE $where
            GROUP BY e.card_id, e.foil, e.condition, e.lang, e.needs_review, COALESCE(e.deck_id, 0), e.for_trade
            ORDER BY $order
            """,
            args,
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(CollectionGroup(
                    cardId = c.getString(0),
                    name = c.getString(1),
                    setCode = c.getString(2),
                    collectorNumber = c.getString(3),
                    foil = c.getInt(4) != 0,
                    condition = c.getString(5),
                    lang = c.getString(10),
                    quantity = c.getInt(6),
                    needsReview = c.getInt(7) != 0,
                    unitPrice = if (c.isNull(8)) null else c.getDouble(8),
                    lastEntryId = c.getLong(9),
                    art = if (c.isNull(11)) null else c.getBlob(11),
                    deckId = if (c.isNull(12)) null else c.getLong(12),
                    colors = c.getString(13).orEmpty(),
                    forTrade = c.getInt(14) != 0,
                    paidTotal = if (c.isNull(15)) null else c.getDouble(15),
                    paidCount = c.getInt(16),
                ))
            }
        }
    }

    /** Valor de una copia (`entries e`): su precio y, si se pide, ajustado por su estado. */
    private fun valueExpr(currency: Currency, kind: PriceKind): String {
        val price = priceExpr(currency, kind)
        val factors = conditionFactors ?: return price
        val cases = factors.entries.joinToString(" ") { (c, pct) -> "WHEN '${c.filter(Char::isLetter)}' THEN ${pct / 100.0}" }
        return "($price) * (CASE e.condition $cases ELSE 1 END)"
    }

    /** Condición SQL (sobre `entries e`) y sus argumentos para un filtro. */
    private fun filterSql(f: CollectionFilter): Pair<String, Array<String>> {
        val parts = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (f.query.isNotBlank()) {
            val also = if (f.alsoNames.isEmpty()) "" else " OR e.name IN (${f.alsoNames.joinToString(",") { "?" }})"
            parts += "(e.name LIKE ? OR e.set_code LIKE ?$also)"
            args += "%${f.query.trim()}%"; args += f.query.trim(); args += f.alsoNames
        }
        if (f.onlyPending) parts += "e.needs_review = 1"
        if (f.forTrade) parts += "e.for_trade = 1"
        f.deckId?.let { parts += "COALESCE(e.deck_id, 0) = CAST(? AS INTEGER)"; args += it.toString() }
        f.format?.let { parts += Legality.sqlPlayable("e.legal", it) }
        if (f.colors.isNotEmpty()) {
            val any = f.colors.filter { it in "WUBRGC" }.map { c ->
                if (c == 'C') "COALESCE(e.colors, '') = ''" else "e.colors LIKE '%$c%'"
            }
            parts += any.joinToString(" OR ", "(", ")")
        }
        return (parts.joinToString(" AND ").ifEmpty { "1" }) to args.toTypedArray()
    }

    private fun seedPrice(db: Db, card: CardPrinting) {
        // Precio del catálogo como punto de partida; la actualización online lo sustituye.
        db.insertWithOnConflict("prices", null, card.prices.toValues(card.id, 0).apply { put("cm_id", card.cardmarketId) },
            Db.CONFLICT_IGNORE)
    }

    private fun Prices.toValues(id: String, updatedAt: Long) = ContentValues().apply {
        put("card_id", id)
        put("eur", eur); put("eur_foil", eurFoil); put("usd", usd); put("usd_foil", usdFoil)
        put("updated_at", updatedAt)
    }

    /** Precios de Scryfall: sin tocar los de la guía de Cardmarket ni su id. */
    private fun Prices.toUpdateValues(updatedAt: Long) = ContentValues().apply {
        put("eur", eur); put("eur_foil", eurFoil); put("usd", usd); put("usd_foil", usdFoil)
        put("updated_at", updatedAt)
    }

    private fun changed() {
        _version.value++
    }

    companion object {
        /** El día de hoy como se guarda en la evolución ("2026-09-27"). */
        fun day(millis: Long = nowMillis()): String = localDay(millis)

        /** Versión del esquema (PRAGMA user_version), como la de SQLiteOpenHelper. */
        const val VERSION = 11

        /** Tablas que se sincronizan con Drive; los precios no: se vuelven a descargar. */
        val SYNC_TABLES = listOf("decks", "entries", "deck_list", "wishlist", "value_history", "alert_log")

        /** Valor de [CollectionFilter.deckId] para "cartas que no están en ningún mazo". */
        const val NO_DECK = 0L

        private const val GROUP_WHERE =
            "card_id = ? AND foil = ? AND condition = ? AND lang = ? AND needs_review = ? AND COALESCE(deck_id, 0) = CAST(? AS INTEGER) " +
                "AND for_trade = CAST(? AS INTEGER)"

        /**
         * Mismo criterio que [Prices.of]: si falta el precio del acabado, se usa el otro.
         * Sin precio de la guía de Cardmarket (aún no descargada), el de tendencia.
         */
        private fun priceExpr(currency: Currency, kind: PriceKind = PriceKind.TREND) = when (currency) {
            Currency.USD -> "CASE WHEN e.foil = 1 THEN COALESCE(p.usd_foil, p.usd) ELSE COALESCE(p.usd, p.usd_foil) END"
            Currency.EUR -> when (kind) {
                PriceKind.TREND -> "CASE WHEN e.foil = 1 THEN COALESCE(p.eur_foil, p.eur) ELSE COALESCE(p.eur, p.eur_foil) END"
                PriceKind.LOW -> "CASE WHEN e.foil = 1 THEN COALESCE(p.eur_low_foil, p.eur_low, p.eur_foil, p.eur) " +
                    "ELSE COALESCE(p.eur_low, p.eur_low_foil, p.eur, p.eur_foil) END"
                PriceKind.AVG30 -> "CASE WHEN e.foil = 1 THEN COALESCE(p.eur_avg30_foil, p.eur_avg30, p.eur_foil, p.eur) " +
                    "ELSE COALESCE(p.eur_avg30, p.eur_avg30_foil, p.eur, p.eur_foil) END"
            }
        }
    }
}
