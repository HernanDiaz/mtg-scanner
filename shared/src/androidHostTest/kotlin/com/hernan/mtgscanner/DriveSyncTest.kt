package com.hernan.mtgscanner

import com.hernan.mtgscanner.data.CollectionStore
import com.hernan.mtgscanner.data.DeckList
import com.hernan.mtgscanner.data.DriveAuth
import com.hernan.mtgscanner.data.DriveFiles
import com.hernan.mtgscanner.data.DriveSync
import com.hernan.mtgscanner.data.DriveSync.Outcome
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Dos móviles con la misma cuenta y un Drive de mentira. */
class DriveSyncTest {
    private class FakeDrive : DriveFiles {
        var file: Pair<DriveSync.Remote, String>? = null
        override suspend fun find(token: String) = file?.first
        override suspend fun upload(token: String, info: DriveSync.Remote, json: String) {
            file = info.copy(id = info.id.ifEmpty { "file1" }) to json
        }
        override suspend fun download(token: String, id: String) = file!!.second
        override suspend fun delete(token: String, id: String) { file = null }
        override suspend fun account(token: String) = "someone@example.com"
    }

    private class FakeAuth(override val deviceName: String) : DriveAuth {
        override suspend fun accessToken() = "token"
        override suspend fun invalidate(token: String) {}
        override suspend fun signOut() {}
    }

    private val drive = FakeDrive()
    private val files = listOf(tempDbFile(), tempDbFile())
    private val stores = files.map(::testStore)
    private val a = stores[0]
    private val b = stores[1]
    private fun sync(store: CollectionStore, name: String) =
        DriveSync(store, FakeAuth(name), printing = { testCatalog::byId }, photos = null, prefs = MemoryPrefs(), drive = drive)

    @AfterTest fun tearDown() {
        stores.forEach { it.close() }
        files.forEach { it.delete() }
    }

    private fun CollectionStore.names() = dumpTables().getValue("entries").let { t ->
        val i = t.columns.indexOf("name"); t.rows.map { it[i] as String }.sorted()
    }

    @Test fun twoPhones() = runBlocking {
        val bolt = testCatalog.printingsOf("Lightning Bolt").first { it.prices.usd != null }
        val shock = testCatalog.printingsOf("Shock").first()
        val deck = a.createDeck("Burn")
        a.add(bolt, false, "NM", needsReview = false, deckId = deck)
        a.setDeckList(deck, listOf(DeckList.Entry("Lightning Bolt", DeckList.Section.MAIN, 4)))
        a.addWish(shock, 2)

        val syncA = sync(a, "Pixel")
        val syncB = sync(b, "iPhone")
        assertEquals(Outcome.NotConnected, syncA.sync())
        assertEquals(Outcome.Uploaded, syncA.connected())
        assertEquals("someone@example.com", syncA.state.value.account)

        // El segundo móvil está vacío: se baja la copia sin preguntar.
        assertEquals(Outcome.Downloaded("Pixel", 1), syncB.connected())
        assertEquals(listOf("Lightning Bolt"), b.names())
        val bDeck = b.decks().single()
        assertEquals("Burn", bDeck.name)
        assertEquals(4, b.deckList(bDeck.id).single().quantity)
        assertEquals(2, b.wishlist(com.hernan.mtgscanner.data.Currency.EUR).single().quantity)
        assertEquals(a.summary(com.hernan.mtgscanner.data.Currency.USD).total, b.summary(com.hernan.mtgscanner.data.Currency.USD).total, 1e-9)
        assertTrue(b.summary(com.hernan.mtgscanner.data.Currency.USD).total > 0, "precio del catálogo")
        assertEquals(Outcome.UpToDate, syncB.sync())
        assertEquals(Outcome.UpToDate, syncA.sync())

        // Cambia uno: el otro lo recibe.
        b.add(shock, false, "NM", needsReview = false)
        assertEquals(Outcome.Uploaded, syncB.sync())
        assertEquals(Outcome.Downloaded("iPhone", 2), syncA.sync())
        assertEquals(listOf("Lightning Bolt", "Shock"), a.names())

        // Cambian los dos: se pregunta; quedarse con lo de este móvil lo sube.
        a.add(bolt, false, "NM", needsReview = false)
        b.add(shock, true, "NM", needsReview = false)
        assertEquals(Outcome.Uploaded, syncB.sync())
        val conflict = syncA.sync()
        assertIs<Outcome.Conflict>(conflict)
        assertEquals("iPhone", conflict.remote.device)
        assertEquals(conflict.remote, syncA.state.value.conflict)
        assertEquals(Outcome.Uploaded, syncA.resolve(useRemote = false))
        assertEquals(null, syncA.state.value.conflict)
        // El iPhone ya había subido lo suyo: recibe lo elegido sin preguntar.
        assertIs<Outcome.Downloaded>(syncB.sync())
        assertEquals(a.names(), b.names())
        assertEquals(Outcome.UpToDate, syncB.sync())

        // Si el iPhone cambia sin subir y el Pixel sube otra cosa, el iPhone pregunta; elige la de Drive.
        b.add(bolt, true, "NM", needsReview = false)
        a.add(shock, false, "LP", needsReview = false)
        assertEquals(Outcome.Uploaded, syncA.sync())
        assertIs<Outcome.Conflict>(syncB.sync())
        assertIs<Outcome.Downloaded>(syncB.resolve(useRemote = true))
        assertEquals(a.names(), b.names())
        assertEquals(Outcome.UpToDate, syncB.sync())

        // Desconectar borrando la copia de Drive.
        assertTrue(syncA.disconnect(deleteRemote = true))
        assertEquals(null, drive.file)
        assertEquals(Outcome.NotConnected, syncA.sync())
    }
}
