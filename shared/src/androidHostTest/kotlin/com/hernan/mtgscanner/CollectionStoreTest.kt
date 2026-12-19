package com.hernan.mtgscanner

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.hernan.mtgscanner.data.CardmarketGuide
import com.hernan.mtgscanner.data.CardmarketPrices
import com.hernan.mtgscanner.data.CollectionExport
import com.hernan.mtgscanner.data.CollectionFilter
import com.hernan.mtgscanner.data.CollectionGroup
import com.hernan.mtgscanner.data.CollectionImport
import com.hernan.mtgscanner.data.CollectionStore
import com.hernan.mtgscanner.data.Currency
import com.hernan.mtgscanner.data.PriceKind
import com.hernan.mtgscanner.data.Prices
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * La colección sobre SQLite real, en la JVM (sin emulador): se ejecuta en cada
 * `./gradlew :shared:testAndroidHostTest` y en GitHub Actions.
 */
class CollectionStoreTest {
    private val dbFile = tempDbFile()
    private lateinit var store: CollectionStore
    private val catalog get() = testCatalog

    private fun openStore() = testStore(dbFile)

    /** Una base de datos como la de una versión anterior de la app. */
    private fun withRawDb(block: (androidx.sqlite.SQLiteConnection) -> Unit) {
        BundledSQLiteDriver().open(dbFile.path).let { db -> try { block(db) } finally { db.close() } }
    }

    @BeforeTest fun setUp() {
        store = openStore()
    }

    @AfterTest fun tearDown() {
        store.close()
        dbFile.delete()
    }

    @Test fun confirmingTheSuggestedPrintingClearsReview() {
        val swamp = catalog.printingsOf("Swamp").first()
        store.add(swamp, foil = false, condition = "NM", needsReview = true, lang = "es")
        val group = store.groups(Currency.EUR).single()
        assertTrue(group.needsReview)

        store.confirm(group)

        assertFalse(store.groups(Currency.EUR).single().needsReview)
        assertEquals(0, store.summary(Currency.EUR).pendingReview)
    }

    /** Borrar varias filas de golpe, deshacerlo (con la foto intacta) y moverlas a un mazo. */
    @Test fun deleteRestoreAndMoveSeveralRows() {
        val swamp = catalog.printingsOf("Swamp").first()
        val bolt = catalog.printingsOf("Lightning Bolt").first()
        val art = ByteArray(288) { it.toByte() }
        store.add(swamp, false, "NM", needsReview = false)
        store.add(swamp, false, "NM", needsReview = false, art = art) // la fila muestra la foto del último escaneo
        store.add(bolt, true, "EX", needsReview = true, lang = "es")
        val shock = catalog.printingsOf("Shock").first()
        store.add(shock, false, "NM", needsReview = false)
        val before = store.groups(Currency.EUR)
        assertEquals(3, before.size)

        val targets = before.filter { it.name != "Shock" }
        val deleted = store.deleteGroups(targets)
        assertEquals(3, deleted.size) // dos pantanos y un rayo
        assertEquals(listOf("Shock"), store.groups(Currency.EUR).map { it.name })

        store.restore(deleted)
        val after = store.groups(Currency.EUR)
        assertEquals(before.map { it.sheetKeyForTest() }.sorted(), after.map { it.sheetKeyForTest() }.sorted())
        assertContentEquals(art, after.single { it.name == "Swamp" }.art)

        val deck = store.createDeck("Pruebas")
        store.moveGroupsToDeck(after.filter { it.name != "Shock" }, deck)
        assertEquals(3, store.groups(Currency.EUR, CollectionFilter(deckId = deck)).sumOf { it.quantity })
        store.moveGroupsToDeck(store.groups(Currency.EUR, CollectionFilter(deckId = deck)), null)
        assertTrue(store.groups(Currency.EUR).all { it.deckId == null })
    }

    private fun CollectionGroup.sheetKeyForTest() = "$cardId|$quantity|$foil|$condition|$lang|$needsReview|$deckId"

    @Test fun newPendingCopyDoesNotUnconfirmReviewedOnes() {
        val swamp = catalog.printingsOf("Swamp").first()
        store.add(swamp, false, "NM", needsReview = true)
        store.add(swamp, false, "NM", needsReview = true)
        store.confirm(store.groups(Currency.EUR).single())
        store.add(swamp, false, "NM", needsReview = true) // se escanea otro pantano

        val groups = store.groups(Currency.EUR)
        assertEquals(2, groups.size)
        assertEquals(1, groups.single { it.needsReview }.quantity)
        assertEquals(2, groups.single { !it.needsReview }.quantity)
    }

    @Test fun reassignMovesOnlyThatRowAndKeepsPhotoArt() {
        val swamps = catalog.printingsOf("Swamp")
        val art = ByteArray(288) { it.toByte() }
        store.add(swamps[0], false, "NM", needsReview = true, art = art)
        val group = store.groups(Currency.EUR).single()
        assertContentEquals(art, group.art)

        store.reassign(group, swamps[1])

        val after = store.groups(Currency.EUR).single()
        assertEquals(swamps[1].id, after.cardId)
        assertFalse(after.needsReview)
    }

    @Test fun searchFilterAndSort() {
        val bolt = catalog.printingsOf("Lightning Bolt").first()
        val swamp = catalog.printingsOf("Swamp").first()
        store.add(bolt, false, "NM", needsReview = false)
        store.add(swamp, false, "NM", needsReview = true)

        assertEquals(listOf("Lightning Bolt"), store.groups(Currency.EUR, CollectionFilter(query = "bolt")).map { it.name })
        assertEquals(listOf("Swamp"), store.groups(Currency.EUR, CollectionFilter(onlyPending = true)).map { it.name })
        assertEquals(listOf("Lightning Bolt", "Swamp"),
            store.groups(Currency.EUR, sort = CollectionStore.Sort.NAME).map { it.name })
    }

    @Test fun decksMoveSomeCopiesFilterAndDelete() {
        val bolt = catalog.printingsOf("Lightning Bolt").first()
        repeat(4) { store.add(bolt, false, "NM", needsReview = false) }
        val goblins = store.createDeck("Goblins")
        store.moveToDeck(store.groups(Currency.EUR).single(), goblins, count = 2)

        assertEquals(2, store.groups(Currency.EUR, CollectionFilter(deckId = goblins)).single().quantity)
        assertEquals(2, store.groups(Currency.EUR, CollectionFilter(deckId = CollectionStore.NO_DECK)).single().quantity)
        assertEquals(4, store.summary(Currency.EUR).cards)
        assertEquals(2, store.summary(Currency.EUR, CollectionFilter(deckId = goblins)).cards)
        assertEquals(listOf(CollectionStore.Deck(goblins, "Goblins", 2)), store.decks())

        store.deleteDeck(goblins) // las cartas vuelven a la colección sin mazo
        assertEquals(4, store.groups(Currency.EUR, CollectionFilter(deckId = CollectionStore.NO_DECK)).sumOf { it.quantity })
        assertTrue(store.decks().isEmpty())
    }

    @Test fun colorFilter() {
        store.add(catalog.printingsOf("Lightning Bolt").first(), false, "NM", needsReview = false)   // R
        store.add(catalog.printingsOf("Counterspell").first(), false, "NM", needsReview = false)     // U
        store.add(catalog.printingsOf("Fire // Ice").first(), false, "NM", needsReview = false)      // UR
        store.add(catalog.printingsOf("Sol Ring").first(), false, "NM", needsReview = false)         // incolora

        fun names(vararg c: Char) = store.groups(Currency.EUR, CollectionFilter(colors = c.toSet()), CollectionStore.Sort.NAME).map { it.name }
        assertEquals(listOf("Fire // Ice", "Lightning Bolt"), names('R'))
        assertEquals(listOf("Counterspell", "Fire // Ice", "Lightning Bolt"), names('R', 'U'))
        assertEquals(listOf("Sol Ring"), names('C'))
    }

    /** Copia de seguridad completa: exportar, sustituir la colección con el fichero y quedar igual. */
    @Test fun backupAndReplaceRestoresEverything() {
        val bolt = catalog.printingsOf("Lightning Bolt").first()
        val swamp = catalog.printingsOf("Swamp").first()
        repeat(3) { store.add(bolt, false, "EX", needsReview = false, lang = "es") }
        store.add(swamp, true, "NM", needsReview = true)
        val deck = store.createDeck("Rojo")
        store.moveToDeck(store.groups(Currency.EUR, CollectionFilter(query = "bolt")).single(), deck, 2)
        val before = snapshot()

        val names = store.decks().associate { it.id to it.name }
        val csv = CollectionExport.csv(
            CollectionExport.lines(store.groups(Currency.EUR), catalog::setName, { names[it] }, detailed = true), Currency.EUR)
        store.add(catalog.printingsOf("Counterspell").first(), false, "NM", needsReview = false) // cambios posteriores
        store.createDeck("Otro")

        val result = CollectionImport.resolve(CollectionImport.parse(csv), lookup)
        assertTrue(result.failed.isEmpty())
        store.import(result.items, replace = true)

        assertEquals(before, snapshot())
        assertEquals(listOf("Rojo"), store.decks().map { it.name })
    }

    /** Añadir no borra nada; los mazos se reutilizan por nombre y lo que no trae mazo va al que se ve. */
    @Test fun addKeepsCollectionAndReusesDecks() {
        store.add(catalog.printingsOf("Swamp").first(), false, "NM", needsReview = false)
        val red = store.createDeck("Rojo")
        val target = store.createDeck("Destino")
        val text = "Cantidad,Nombre,Código,Número,Mazo" + NL + "2,Lightning Bolt,M11,149,rojo" + NL + "1,Counterspell,,," + NL
        val result = CollectionImport.resolve(CollectionImport.parse(text), lookup)

        assertEquals(3, store.import(result.items, replace = false, defaultDeck = target))

        assertEquals(4, store.summary(Currency.EUR).cards)
        assertEquals(listOf("Destino", "Rojo"), store.decks().map { it.name })
        assertEquals("m11", store.groups(Currency.EUR, CollectionFilter(deckId = red)).single().setCode)
        assertEquals("Counterspell", store.groups(Currency.EUR, CollectionFilter(deckId = target)).single().name)
    }

    @Test fun catalogFindsNamesAndSetsWrittenByPeople() {
        assertEquals("Lightning Bolt", catalog.printingsOfAnyName("lightning bolt").first().name)
        assertEquals("Lightning Bolt", catalog.printingsOfAnyName("Relámpago").first().name)
        assertEquals("Delver of Secrets // Insectile Aberration", catalog.printingsOfAnyName("Delver of Secrets").first().name)
        assertTrue(catalog.printingsOfAnyName("Carta que no existe").isEmpty())
        assertEquals("es", catalog.languageOfName("Relámpago"))
        assertEquals("fr", catalog.languageOfName("Foudre"))
        assertEquals("de", catalog.languageOfName("Blitzschlag"))
        assertEquals(null, catalog.languageOfName("lightning bolt"))
        assertEquals(null, catalog.languageOfName("Insectile Aberration"))
        assertEquals("m11", catalog.setCodeFor("M11"))
        assertEquals("m11", catalog.setCodeFor("Magic 2011"))
        assertEquals(null, catalog.setCodeFor("Edición inventada"))
    }

    private val lookup by lazy {
        object : CollectionImport.Lookup {
            override fun byId(id: String) = catalog.byId(id)
            override fun bySetAndNumber(setCode: String, numberNorm: String) = catalog.bySetAndNumber(setCode, numberNorm)
            override fun printingsOf(name: String) = catalog.printingsOfAnyName(name)
            override fun setCode(value: String) = catalog.setCodeFor(value)
            override fun languageOfName(name: String) = catalog.languageOfName(name)
        }
    }

    /** Todo lo que se guarda de cada fila, con el nombre del mazo en vez de su id. */
    private fun snapshot(): Set<List<Any?>> {
        val names = store.decks().associate { it.id to it.name }
        return store.groups(Currency.EUR).map {
            listOf(it.cardId, it.foil, it.condition, it.lang, it.needsReview, it.quantity, names[it.deckId], it.colors)
        }.toSet()
    }

    @Test fun cardmarketGuideIsParsedStreaming() {
        val json = """{"version":1,"priceGuides":[
            {"idProduct":1,"idCategory":1,"avg":0.09,"low":0.02,"trend":0.07,"avg30":0.09,"low-foil":0.05,"trend-foil":0.38,"avg30-foil":0.36},
            {"idProduct":2,"low":0.5,"trend":0,"avg30":null},
            {"idProduct":3,"low":9.99}]}"""
        val prices = CardmarketPrices.parse(okio.Buffer().writeUtf8(json), setOf(1, 2))
        assertEquals(setOf(1, 2), prices.keys)
        assertEquals(CardmarketGuide(trend = 0.07, trendFoil = 0.38, low = 0.02, lowFoil = 0.05, avg30 = 0.09, avg30Foil = 0.36), prices[1])
        assertEquals(CardmarketGuide(low = 0.5), prices[2]) // 0 y null = sin precio
    }

    /** El valor de la colección según el precio elegido; sin datos de la guía, el de tendencia. */
    @Test fun priceKinds() {
        val bolt = catalog.printingsOf("Lightning Bolt").first { it.cardmarketId != null }
        val swamp = catalog.printingsOf("Swamp").first { it.cardmarketId != null && it.cardmarketId != bolt.cardmarketId }
        store.add(bolt, false, "NM", needsReview = false)
        store.add(swamp, false, "NM", needsReview = false)
        store.updatePrices(mapOf(bolt.id to Prices(2.0, 3.0, null, null), swamp.id to Prices(0.2, null, null, null)))
        store.updateCardmarketPrices(mapOf(bolt.cardmarketId!! to CardmarketGuide(trend = 2.5, low = 1.0, avg30 = 2.2)))

        assertEquals(setOf(bolt.cardmarketId, swamp.cardmarketId), store.cardmarketIds())
        assertEquals(2.7, store.summary(Currency.EUR).total, 1e-9)                       // 2.5 (tendencia de hoy) + 0.2
        assertEquals(1.2, store.summary(Currency.EUR, kind = PriceKind.LOW).total, 1e-9)    // 1.0 + 0.2 (sin guía)
        assertEquals(2.4, store.summary(Currency.EUR, kind = PriceKind.AVG30).total, 1e-9)
        // Scryfall no borra lo de Cardmarket.
        store.updatePrices(mapOf(bolt.id to Prices(2.1, 3.0, 1.9, null)))
        assertEquals(1.2, store.summary(Currency.EUR, kind = PriceKind.LOW).total, 1e-9)
    }

    /** Con euros los precios salen solo de la guía de Cardmarket: no se llama a Scryfall. */
    @Test fun euroPricesOnlyFromCardmarketGuide(): Unit = kotlinx.coroutines.runBlocking {
        val bolt = catalog.printingsOf("Lightning Bolt").first { it.cardmarketId != null }
        store.add(bolt, false, "NM", needsReview = false)
        var asked: Set<Int>? = null
        val guide = object : com.hernan.mtgscanner.data.CardmarketGuideSource {
            override suspend fun pricesFor(ids: Set<Int>): Map<Int, CardmarketGuide> {
                asked = ids
                return ids.associateWith { CardmarketGuide(trend = 4.2) }
            }
        }
        // Sin red: si intentara llamar a Scryfall, fallaría.
        val updated = com.hernan.mtgscanner.data.PriceUpdater(store, guide).updateAll(Currency.EUR)
        assertEquals(1, updated)
        assertEquals<Set<Int>?>(setOf(bolt.cardmarketId!!), asked)
        assertEquals(4.2, store.summary(Currency.EUR).total, 1e-9)
        assertTrue(store.oldestPriceUpdate()!! > 0)
    }

    /** La moneda inicial depende del país del móvil. */
    @Test fun defaultCurrencyByRegion() {
        val s = com.hernan.mtgscanner.data.Settings
        assertEquals(Currency.EUR, s.defaultCurrency("ES"))
        assertEquals(Currency.EUR, s.defaultCurrency("de"))
        assertEquals(Currency.EUR, s.defaultCurrency("GB"))
        assertEquals(Currency.EUR, s.defaultCurrency(null))
        assertEquals(Currency.USD, s.defaultCurrency("US"))
        assertEquals(Currency.USD, s.defaultCurrency("MX"))
        assertEquals(Currency.USD, s.defaultCurrency("JP"))
    }

    /** Desde la versión 4 (la actual del móvil): se conservan los precios y se añade la guía. */
    @Test fun upgradesFromVersion4() {
        store.close()
        dbFile.delete()
        val bolt = catalog.printingsOf("Lightning Bolt").first { it.cardmarketId != null }
        withRawDb { db ->
            db.execSQL("""
                CREATE TABLE entries (id INTEGER PRIMARY KEY AUTOINCREMENT, card_id TEXT NOT NULL, name TEXT NOT NULL,
                  set_code TEXT NOT NULL, collector_number TEXT NOT NULL, foil INTEGER NOT NULL, condition TEXT NOT NULL,
                  lang TEXT NOT NULL DEFAULT 'en', needs_review INTEGER NOT NULL, added_at INTEGER NOT NULL, art BLOB,
                  deck_id INTEGER, colors TEXT)
            """)
            db.execSQL("CREATE TABLE prices (card_id TEXT PRIMARY KEY, eur REAL, eur_foil REAL, usd REAL, usd_foil REAL, updated_at INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE decks (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL)")
            db.execSQL("INSERT INTO entries (card_id, name, set_code, collector_number, foil, condition, needs_review, added_at, colors) " +
                "VALUES ('${bolt.id}', 'Lightning Bolt', '${bolt.setCode}', '${bolt.collectorNumber}', 0, 'NM', 0, 0, 'R')")
            db.execSQL("INSERT INTO prices VALUES ('${bolt.id}', 1.5, NULL, NULL, NULL, 0)")
            db.execSQL("PRAGMA user_version = 4")
        }
        store = openStore()
        assertEquals(1.5, store.summary(Currency.EUR).total, 1e-9)
        assertTrue(store.cardmarketIds().isEmpty())
        store.backfillCardmarketIds { id -> catalog.byId(id)?.cardmarketId }
        assertEquals(setOf(bolt.cardmarketId), store.cardmarketIds())
        assertTrue(store.wishlist(Currency.EUR).isEmpty()) // v6: la lista de deseos se crea
        assertTrue(store.valueHistory(Currency.EUR, PriceKind.TREND).isEmpty()) // v7: la evolución también
        assertTrue(store.groups(Currency.EUR, CollectionFilter(format = "modern")).isEmpty()) // v8: sin legalidad aún
        store.updateLegality(catalog::legalityOf)
        assertEquals("Lightning Bolt", store.groups(Currency.EUR, CollectionFilter(format = "modern")).single().name)
    }

    /** Ficha de carta: cambiar estado y foil, copias de la carta y precios guardados. */
    @Test fun cardSheetEdits() {
        val bolts = catalog.printingsOf("Lightning Bolt").filter { it.cardmarketId != null }
        repeat(2) { store.add(bolts[0], false, "NM", needsReview = false) }
        store.add(bolts[1], false, "NM", needsReview = false)
        assertEquals(3, store.copiesOf("Lightning Bolt"))

        val g = store.groups(Currency.EUR).single { it.cardId == bolts[0].id }
        store.setCondition(g, "EX")
        val ex = store.groups(Currency.EUR).single { it.cardId == bolts[0].id }
        assertEquals("EX", ex.condition)
        assertEquals(2, ex.quantity)
        store.setFoil(ex, true)
        assertTrue(store.groups(Currency.EUR).single { it.cardId == bolts[0].id }.foil)

        store.updatePrices(mapOf(bolts[0].id to Prices(1.0, 2.0, 3.0, 4.0)))
        store.updateCardmarketPrices(mapOf(bolts[0].cardmarketId!! to CardmarketGuide(trend = 1.1, low = 0.5, avg30Foil = 2.5)))
        val p = store.storedPrices(bolts[0].id)!!
        assertEquals(1.1, p.eur!!, 1e-9)
        assertEquals(0.5, p.eurLow!!, 1e-9)
        assertEquals(2.5, p.eurAvg30Foil!!, 1e-9)
        assertEquals(3.0, p.usd!!, 1e-9)
        assertTrue(p.updatedAt > 0)
    }

    /** Ficha por grupos: cambiar solo unas copias las separa; al volver a igualarlas se juntan. */
    @Test fun editSomeCopies() {
        val bolts = catalog.printingsOf("Lightning Bolt")
        repeat(20) { store.add(bolts[0], false, "NM", needsReview = false, lang = "es") }
        fun groups() = store.groups(Currency.EUR).associate { "${it.cardId == bolts[0].id}|${it.condition}|${it.lang}|${it.foil}" to it.quantity }

        val all = store.groups(Currency.EUR).single()
        store.editCopies(all, 5, CollectionStore.CopyChange(condition = "LP"))
        assertEquals(mapOf("true|NM|es|false" to 15, "true|LP|es|false" to 5), groups())

        // Sobre las 5 LP: 1 foil en inglés.
        val lp = store.groups(Currency.EUR).single { it.condition == "LP" }
        store.editCopies(lp, 1, CollectionStore.CopyChange(lang = "en", foil = true))
        assertEquals(mapOf("true|NM|es|false" to 15, "true|LP|es|false" to 4, "true|LP|en|true" to 1), groups())

        // Las 4 LP vuelven a NM y se juntan con las otras.
        store.editCopies(store.groups(Currency.EUR).single { it.condition == "LP" && !it.foil }, 99, CollectionStore.CopyChange(condition = "NM"))
        assertEquals(mapOf("true|NM|es|false" to 19, "true|LP|en|true" to 1), groups())

        // Quitar 3 y deshacer; cambiar la edición de 2 (con su idioma).
        val nm = store.groups(Currency.EUR).single { it.condition == "NM" }
        val removed = store.deleteCopies(nm, 3)
        assertEquals(3, removed.size)
        assertEquals(16, store.groups(Currency.EUR).single { it.condition == "NM" }.quantity)
        store.restore(removed)
        store.reassignCopies(store.groups(Currency.EUR).single { it.condition == "NM" }, 2, bolts[1], lang = "it")
        assertEquals(mapOf("true|NM|es|false" to 17, "true|LP|en|true" to 1, "false|NM|it|false" to 2), groups())

        // Mover 4 a un mazo.
        val deck = store.createDeck("Burn")
        store.editCopies(store.groups(Currency.EUR).single { it.cardId == bolts[0].id && it.condition == "NM" }, 4,
            CollectionStore.CopyChange(deckId = deck, moveDeck = true))
        assertEquals(4, store.groups(Currency.EUR, CollectionFilter(deckId = deck)).single().quantity)

        // Selección: todo a EX.
        store.setConditionMany(store.groups(Currency.EUR), "EX")
        assertTrue(store.groups(Currency.EUR).all { it.condition == "EX" })
    }

    /** Copias pendientes de revisar: cambiar su estado no las da por revisadas; confirmar unas sí. */
    @Test fun editSomePendingCopies() {
        val swamp = testCatalog.printingsOf("Swamp").first()
        repeat(3) { store.add(swamp, false, "NM", needsReview = true) }
        store.editCopies(groups().single(), 2, CollectionStore.CopyChange(condition = "EX"))
        assertEquals(mapOf("NM" to true, "EX" to true), groups().associate { it.condition to it.needsReview })
        assertEquals(3, store.summary(Currency.EUR).pendingReview)

        store.editCopies(groups().single { it.condition == "EX" }, 1, CollectionStore.CopyChange(confirm = true))
        assertEquals(2, store.summary(Currency.EUR).pendingReview)
        assertEquals(1, groups().single { !it.needsReview }.quantity)
    }

    /** Más copias de las que hay = todas; ninguna = nada; los demás grupos de la carta no se tocan. */
    @Test fun editCopiesLimits() {
        val bolt = testCatalog.printingsOf("Lightning Bolt").first()
        val deck = store.createDeck("Burn")
        repeat(2) { store.add(bolt, false, "NM", needsReview = false) }
        repeat(2) { store.add(bolt, false, "NM", needsReview = false, deckId = deck) }
        val loose = groups().single { it.deckId == null }

        store.editCopies(loose, 0, CollectionStore.CopyChange(condition = "LP"))
        assertTrue(groups().all { it.condition == "NM" })
        assertTrue(store.deleteCopies(loose, 0).isEmpty())

        store.editCopies(loose, 99, CollectionStore.CopyChange(condition = "LP"))
        assertEquals(mapOf(null to "LP", deck to "NM"), groups().associate { it.deckId to it.condition })
        assertEquals(4, store.summary(Currency.EUR).cards)

        // Sin cambios no se toca nada (ni se avisa a la pantalla).
        val version = store.version.value
        store.editCopies(groups().first(), 1, CollectionStore.CopyChange())
        assertEquals(version, store.version.value)
    }

    /** Las copias que se cambian son las últimas escaneadas; quitar y deshacer conserva sus ids (y sus fotos). */
    @Test fun editCopiesTakesTheNewestAndKeepsIds() {
        val bolt = testCatalog.printingsOf("Lightning Bolt").first()
        val ids = List(4) { store.add(bolt, false, "NM", needsReview = false) }
        store.editCopies(groups().single(), 1, CollectionStore.CopyChange(condition = "LP"))
        assertEquals(listOf(ids.last()), store.entryIds(groups().single { it.condition == "LP" }))

        val nm = groups().single { it.condition == "NM" }
        val removed = store.deleteCopies(nm, 2)
        store.restore(removed)
        assertEquals(ids.toSet(), store.allEntryIds())
    }

    /** Las copias elegidas por su foto son las que cambian, aunque no sean las últimas; las de otro grupo no. */
    @Test fun editChosenCopies() {
        val bolt = testCatalog.printingsOf("Lightning Bolt").first()
        val ids = List(4) { store.add(bolt, false, "NM", needsReview = false) }
        val other = store.add(bolt, false, "MP", needsReview = false)
        val nm = groups().single { it.condition == "NM" }
        store.editCopies(nm, 1, CollectionStore.CopyChange(condition = "LP"), chosen = listOf(ids[0], ids[2], other))
        assertEquals(setOf(ids[0], ids[2]), store.entryIds(groups().single { it.condition == "LP" }).toSet())
        assertEquals(listOf(other), store.entryIds(groups().single { it.condition == "MP" }))

        val removed = store.deleteCopies(groups().single { it.condition == "NM" }, 2, chosen = listOf(ids[1]))
        assertEquals(1, removed.size)
        assertEquals(listOf(ids[3]), store.entryIds(groups().single { it.condition == "NM" }))

        val shock = testCatalog.printingsOf("Shock").first()
        store.reassignCopies(groups().single { it.condition == "LP" }, 2, shock, chosen = listOf(ids[2]))
        assertEquals(listOf(ids[2]), store.entryIds(groups().single { it.cardId == shock.id }))
    }

    /** Una carta repartida en varios grupos se exporta línea a línea y la copia de seguridad la deja igual. */
    @Test fun splitGroupsSurviveExportAndBackup() {
        // Una edición que existe en normal y en foil (en las demás el acabado va con la edición).
        val bolt = testCatalog.printingsOf("Lightning Bolt").first { it.hasFoil && it.hasNonfoil }
        repeat(20) { store.add(bolt, false, "NM", needsReview = false, lang = "es") }
        store.editCopies(groups().single(), 5, CollectionStore.CopyChange(condition = "LP"))
        store.editCopies(groups().single { it.condition == "LP" }, 1, CollectionStore.CopyChange(foil = true, lang = "en"))
        val deck = store.createDeck("Burn")
        store.editCopies(groups().single { it.condition == "NM" }, 4, CollectionStore.CopyChange(deckId = deck, moveDeck = true))
        assertEquals(4, groups().size)
        val before = snapshot()

        val names = store.decks().associate { it.id to it.name }
        val lines = CollectionExport.lines(groups(), catalog::setName, { names[it] }, detailed = true)
        assertEquals(4, lines.size)
        assertEquals(20, lines.sumOf { it.quantity })

        val csv = CollectionExport.csv(lines, Currency.EUR)
        val result = CollectionImport.resolve(CollectionImport.parse(csv), lookup)
        assertTrue(result.failed.isEmpty())
        store.import(result.items, replace = true)
        assertEquals(before, snapshot())
    }

    private fun groups() = store.groups(Currency.EUR)

    @Test fun wishlist() {
        val bolt = catalog.printingsOf("Lightning Bolt").first()
        store.addWish(bolt, 3)
        store.addWish(bolt, 2)   // comprobar otra vez el mismo mazo no suma
        assertEquals(3, store.wishlist(Currency.EUR).single().quantity)
        assertTrue(bolt.id in store.distinctCardIds()) // sus precios se actualizan

        assertTrue(store.fulfillWish("Lightning Bolt"))
        assertEquals(2, store.wishlist(Currency.EUR).single().quantity)
        store.unfulfillWish(bolt)
        assertEquals(3, store.wishlist(Currency.EUR).single().quantity)
        store.setWishQuantity("Lightning Bolt", 0)
        assertTrue(store.wishlist(Currency.EUR).isEmpty())
        assertFalse(store.fulfillWish("Lightning Bolt"))

        store.add(bolt, false, "NM", needsReview = false)
        store.add(catalog.printingsOf("Lightning Bolt")[1], false, "NM", needsReview = false)
        assertEquals(mapOf("Lightning Bolt" to 2), store.ownedByName())
    }

    /** Evolución: el valor de cada día y qué cartas han cambiado de precio desde una fecha. */
    @Test fun valueHistoryAndMovers() {
        val bolt = catalog.printingsOf("Lightning Bolt").first()
        val sol = catalog.printingsOf("Sol Ring").first()
        repeat(2) { store.add(bolt, false, "NM", needsReview = false) }
        store.add(sol, true, "NM", needsReview = false)
        store.updatePrices(mapOf(bolt.id to Prices(1.0, 3.0, 1.1, null), sol.id to Prices(2.0, 5.0, null, null)))
        store.recordValue("2026-09-01")
        store.recordPrices("2026-09-01")

        store.updatePrices(mapOf(bolt.id to Prices(1.5, 3.0, 1.1, null), sol.id to Prices(2.0, 4.0, null, null)))
        store.recordValue("2026-09-02")
        store.recordValue("2026-09-02") // el mismo día se sobrescribe

        val h = store.valueHistory(Currency.EUR, PriceKind.TREND)
        assertEquals(listOf("2026-09-01", "2026-09-02"), h.map { it.day })
        assertEquals(2 * 1.0 + 5.0, h[0].value, 1e-9)   // Sol Ring foil: su precio foil
        assertEquals(2 * 1.5 + 4.0, h[1].value, 1e-9)
        assertEquals(listOf("2026-09-02"), store.valueHistory(Currency.EUR, PriceKind.TREND, since = "2026-09-02").map { it.day })

        val movers = store.movers(Currency.EUR, PriceKind.TREND, since = "2026-09-01").associateBy { it.name }
        assertEquals(0.5, movers.getValue("Lightning Bolt").change, 1e-9)
        assertEquals(2, movers.getValue("Lightning Bolt").quantity)
        assertEquals(-1.0, movers.getValue("Sol Ring").change, 1e-9) // foil: 5 -> 4
    }

    /** Valor según el estado: cada copia vale su precio por el porcentaje de su estado. */
    @Test fun conditionFactors() {
        val bolt = catalog.printingsOf("Lightning Bolt").first()
        store.add(bolt, false, "NM", needsReview = false)
        store.add(bolt, false, "EX", needsReview = false)
        store.add(bolt, false, "PO", needsReview = false)
        store.updatePrices(mapOf(bolt.id to Prices(10.0, null, null, null)))
        assertEquals(30.0, store.summary(Currency.EUR).total, 1e-9)

        store.conditionFactors = mapOf("NM" to 100, "EX" to 85)   // PO sin porcentaje: 100 %
        assertEquals(10.0 + 8.5 + 10.0, store.summary(Currency.EUR).total, 1e-9)
        assertEquals(8.5, store.groups(Currency.EUR).single { it.condition == "EX" }.unitPrice!!, 1e-9)

        store.conditionFactors = null
        assertEquals(30.0, store.summary(Currency.EUR).total, 1e-9)
    }

    /** Filtro por formato y legalidad de un mazo, con los datos reales del catálogo. */
    @Test fun formatFilterAndDeckLegality() {
        val bolt = catalog.printingsOf("Lightning Bolt").first()
        val sol = catalog.printingsOf("Sol Ring").first()
        val deck = store.createDeck("Pruebas")
        repeat(4) { store.add(bolt, false, "NM", needsReview = false, deckId = deck) }
        store.add(sol, false, "NM", needsReview = false, deckId = deck)

        fun names(format: String) = store.groups(Currency.EUR, CollectionFilter(format = format)).map { it.name }.toSet()
        assertEquals(setOf("Lightning Bolt"), names("modern"))
        assertEquals(setOf("Lightning Bolt", "Sol Ring"), names("commander"))
        assertEquals(setOf("Lightning Bolt", "Sol Ring"), names("vintage"))   // Sol Ring restringida: se puede jugar

        val problems = store.formatProblems(CollectionFilter(deckId = deck))
        assertEquals(1, problems["modern"])     // Sol Ring
        assertEquals(1, problems["legacy"])     // Sol Ring, prohibida
        assertEquals(0, problems["vintage"])
        assertEquals(5, problems["standard"])   // ninguna de las dos: 4 Bolt + 1 Sol Ring
    }

    @Test fun cardDetailsFromScryfallJson() {
        val json = ("""{"name":"Delver of Secrets // Insectile Aberration",
            "legalities":{"modern":"legal","vintage":"restricted","standard":"not_legal"},
            "purchase_uris":{"cardmarket":"https://cardmarket.example/delver"},
            "scryfall_uri":"https://scryfall.example/delver","artist":"Nils Hamm",
            "card_faces":[
              {"name":"Delver of Secrets","mana_cost":"{U}","type_line":"Creature — Human Wizard","oracle_text":"At the beginning...","power":"1","toughness":"1"},
              {"name":"Insectile Aberration","mana_cost":"","type_line":"Creature — Human Insect","oracle_text":"Flying","power":"3","toughness":"2"}]}""")
        val d = com.hernan.mtgscanner.data.CardDetails.parse(json)
        assertEquals(listOf("Delver of Secrets", "Insectile Aberration"), d.faces.map { it.name })
        assertEquals("{U}", d.faces[0].manaCost)
        assertEquals(null, d.faces[1].manaCost) // "" = sin coste
        assertEquals("Nils Hamm", d.faces[1].artist)
        assertEquals("restricted", d.legalities["vintage"])
        assertEquals("https://cardmarket.example/delver", d.cardmarketUrl)
    }

    /** El móvil con la versión anterior (base de datos v3) conserva sus cartas y recupera los colores. */
    @Test fun upgradesFromVersion3AndBackfillsColors() {
        store.close()
        dbFile.delete()
        val bolt = catalog.printingsOf("Lightning Bolt").first()
        withRawDb { db ->
            db.execSQL("""
                CREATE TABLE entries (id INTEGER PRIMARY KEY AUTOINCREMENT, card_id TEXT NOT NULL, name TEXT NOT NULL,
                  set_code TEXT NOT NULL, collector_number TEXT NOT NULL, foil INTEGER NOT NULL, condition TEXT NOT NULL,
                  lang TEXT NOT NULL DEFAULT 'en', needs_review INTEGER NOT NULL, added_at INTEGER NOT NULL, art BLOB)
            """)
            db.execSQL("CREATE TABLE prices (card_id TEXT PRIMARY KEY, eur REAL, eur_foil REAL, usd REAL, usd_foil REAL, updated_at INTEGER NOT NULL)")
            db.execSQL("INSERT INTO entries (card_id, name, set_code, collector_number, foil, condition, needs_review, added_at) " +
                "VALUES ('${bolt.id}', 'Lightning Bolt', '${bolt.setCode}', '${bolt.collectorNumber}', 0, 'NM', 0, 0)")
            db.execSQL("PRAGMA user_version = 3")
        }
        store = openStore()
        assertTrue(store.groups(Currency.EUR, CollectionFilter(colors = setOf('R'))).isEmpty()) // aún sin colores
        store.backfillColors { id -> catalog.byId(id)?.colors }
        assertEquals("Lightning Bolt", store.groups(Currency.EUR, CollectionFilter(colors = setOf('R'))).single().name)
        assertTrue(store.decks().isEmpty())
    }

    /** Los móviles con la versión anterior (base de datos v2) conservan sus cartas. */
    @Test fun upgradesFromVersion2() {
        store.close()
        dbFile.delete()
        withRawDb { db ->
            db.execSQL("""
                CREATE TABLE entries (id INTEGER PRIMARY KEY AUTOINCREMENT, card_id TEXT NOT NULL, name TEXT NOT NULL,
                  set_code TEXT NOT NULL, collector_number TEXT NOT NULL, foil INTEGER NOT NULL, condition TEXT NOT NULL,
                  lang TEXT NOT NULL DEFAULT 'en', needs_review INTEGER NOT NULL, added_at INTEGER NOT NULL)
            """)
            db.execSQL("CREATE TABLE prices (card_id TEXT PRIMARY KEY, eur REAL, eur_foil REAL, usd REAL, usd_foil REAL, updated_at INTEGER NOT NULL)")
            db.execSQL("INSERT INTO entries (card_id, name, set_code, collector_number, foil, condition, needs_review, added_at) " +
                "VALUES ('x', 'Old Card', 'lea', '1', 0, 'NM', 1, 0)")
            db.execSQL("PRAGMA user_version = 2")
        }
        store = openStore()
        val g = store.groups(Currency.EUR).single()
        assertEquals("Old Card", g.name)
        assertEquals(null, g.art)
    }

    private companion object {
        const val DB = "test_collection.db"
        const val NL = "\n"
    }

    /** Avisos: precio objetivo de la lista de deseos (una vez hasta que vuelva a subir) y subidas en una semana. */
    @Test fun priceAlerts() {
        val settings = com.hernan.mtgscanner.data.Settings(MemoryPrefs())
        val bolt = catalog.printingsOf("Lightning Bolt").first()
        val wish = catalog.printingsOf("Counterspell").first()
        val day = 24L * 60 * 60 * 1000
        val now = 1_800_000_000_000L
        fun prices(b: Double, w: Double) = store.updatePrices(mapOf(bolt.id to Prices(b, null, null, null), wish.id to Prices(w, null, null, null)))
        fun check() = com.hernan.mtgscanner.data.PriceAlerts.check(store, settings, now).map { it.kind to it.name }

        store.add(bolt, false, "NM", needsReview = false)
        store.addWish(wish, 1)
        prices(2.0, 5.0)
        store.recordPrices(com.hernan.mtgscanner.data.localDay(now - 6 * day))
        assertFalse(com.hernan.mtgscanner.data.PriceAlerts.wanted(store, settings))

        store.setWishTarget(wish.name, 4.0, Currency.EUR)
        settings.setMoverAlerts(true)
        assertTrue(com.hernan.mtgscanner.data.PriceAlerts.wanted(store, settings))
        assertEquals(emptyList(), check())

        prices(3.5, 3.5) // Bolt +75 % (+1,50 €) y Counterspell por debajo del objetivo
        assertEquals(setOf("TARGET" to wish.name, "RISE" to bolt.name), check().toSet())
        assertEquals(emptyList(), check()) // no se repiten
        assertEquals(2, store.alertsSince(com.hernan.mtgscanner.data.localDay(now - day)).size)

        prices(3.5, 4.5)
        assertEquals(emptyList(), check())
        prices(3.5, 3.9) // ha vuelto a bajar del objetivo: avisa otra vez
        assertEquals(listOf("TARGET" to wish.name), check())

        settings.setMoverThreshold(100)
        store.setWishTarget(wish.name, null, Currency.EUR)
        assertEquals(emptyList(), check())
    }

    /** La lista de un mazo: se guarda, se compara con las copias y sobrevive a restaurar una copia (Sustituir). */
    @Test fun deckListSurvivesReplaceImport() {
        val bolt = catalog.printingsOf("Lightning Bolt").first()
        val deck = store.createDeck("Burn")
        store.add(bolt, false, "NM", needsReview = false, deckId = deck)
        store.add(bolt, false, "NM", needsReview = false)
        val text = "Deck\n4 Lightning Bolt\n20 Mountain\n\nSideboard\n2 Smash to Smithereens\n1 Not A Real Card"
        val (entries, failed) = com.hernan.mtgscanner.data.DeckList.read(text, catalog.importLookup)
        assertEquals(listOf("1 Not A Real Card"), failed.map { it.text })
        store.setDeckList(deck, entries)
        assertEquals(mapOf(deck to 24), store.deckListSizes())
        assertEquals(listOf(com.hernan.mtgscanner.data.DeckList.Entry("Lightning Bolt", com.hernan.mtgscanner.data.DeckList.Section.MAIN, 1, bolt.id)),
            store.deckContentsAsList(deck))
        assertEquals(mapOf("Lightning Bolt" to 1), store.ownedInDeck(deck))

        // Restaurar una copia: el mazo vuelve a crearse (otro id) y la lista va con él.
        val items = CollectionImportHelper.items(bolt, "Burn")
        store.import(items, replace = true)
        val newDeck = store.decks().single { it.name == "Burn" }.id
        assertEquals(3, store.deckList(newDeck).size)
        assertEquals(24, store.deckListSizes()[newDeck])

        store.deleteDeck(newDeck)
        assertTrue(store.deckListSizes().isEmpty())
    }

    @Test fun deckNamesStayUnique() {
        val a = store.createDeck("Verde")
        val b = store.createDeck(" verde ")
        assertEquals("verde (2)", store.deckName(b))
        store.renameDeck(a, "VERDE")
        assertEquals("VERDE", store.deckName(a))
        val c = store.createDeck("Rojo")
        store.renameDeck(c, "Verde")
        assertEquals("Verde (3)", store.deckName(c))
    }
}

private object CollectionImportHelper {
    fun items(card: com.hernan.mtgscanner.data.CardPrinting, deck: String) = listOf(
        com.hernan.mtgscanner.data.CollectionImport.Item(card, 1, false, "NM", "en", false, deck),
    )
}
