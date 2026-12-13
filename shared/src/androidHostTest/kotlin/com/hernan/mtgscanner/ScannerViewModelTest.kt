package com.hernan.mtgscanner

import com.hernan.mtgscanner.data.CardPrinting
import com.hernan.mtgscanner.data.CollectionStore
import com.hernan.mtgscanner.data.Currency
import com.hernan.mtgscanner.data.PriceUpdater
import com.hernan.mtgscanner.data.Settings
import com.hernan.mtgscanner.scan.CollectorInfo
import com.hernan.mtgscanner.scan.FrameResult
import com.hernan.mtgscanner.scan.ScanFrame
import com.hernan.mtgscanner.ui.AppServices
import com.hernan.mtgscanner.ui.PlatformFiles
import com.hernan.mtgscanner.ui.ScannerViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * El escáner sin cámara: se le pasan fotogramas ya reconocidos y se comprueba lo que
 * guarda, y que corregir o deshacer la última carta solo toca esa copia.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScannerViewModelTest {
    private val dbFile = tempDbFile()
    private lateinit var store: CollectionStore
    private lateinit var vm: ScannerViewModel

    @BeforeTest fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        store = testStore(dbFile)
        vm = ScannerViewModel(services(store))
    }

    @AfterTest fun tearDown() {
        Dispatchers.resetMain()
        store.close()
        dbFile.delete()
    }

    /**
     * Pone [p] delante de la cámara hasta que se guarda. Una lectura exacta se acepta al
     * primer fotograma; una dudosa, tras verla un rato (ver ScanSession).
     */
    private fun scan(p: CardPrinting, exact: Boolean = true, lang: String = "en") {
        val before = vm.ui.value.lastAdded?.entryId
        waitUntil {
            vm.onFrame(FrameResult(p.name, p, exact, CollectorInfo(), lang), null) { FakeFrame }
            Thread.sleep(50)
            vm.ui.value.lastAdded?.entryId.let { it != null && it != before }
        }
    }

    private fun groups() = store.groups(Currency.EUR)

    @Test fun scannedCardIsSavedWithDefaultCondition() {
        val bolt = testCatalog.printingsOf("Lightning Bolt").first()
        scan(bolt, lang = "es")
        val last = vm.ui.value.lastAdded!!
        assertEquals(bolt.id, last.printing.id)
        assertEquals("NM", last.condition)
        assertFalse(last.needsReview)
        val g = groups().single()
        assertEquals(listOf(bolt.id, "NM", "es"), listOf(g.cardId, g.condition, g.lang))
    }

    /** Estado, idioma y edición de la última carta: solo esa copia, no las iguales de antes. */
    @Test fun correctingTheLastCardOnlyTouchesThatCopy() {
        val bolts = testCatalog.printingsOf("Lightning Bolt")
        repeat(3) { store.add(bolts[0], false, "NM", needsReview = false) }
        scan(bolts[0])
        assertEquals(4, groups().single().quantity)

        vm.setLastCondition("LP")
        waitUntil { groups().size == 2 }
        assertEquals("LP", vm.ui.value.lastAdded!!.condition)
        assertEquals(mapOf("NM" to 3, "LP" to 1), groups().associate { it.condition to it.quantity })

        vm.setLastLanguage("it")
        waitUntil { groups().any { it.lang == "it" } }
        vm.changeLastEdition(bolts[1])
        waitUntil { groups().any { it.cardId == bolts[1].id } }
        val moved = groups().single { it.cardId == bolts[1].id }
        assertEquals(listOf(1, "LP", "it"), listOf(moved.quantity, moved.condition, moved.lang))
        assertEquals(3, groups().single { it.cardId == bolts[0].id }.quantity)
    }

    @Test fun doubtfulEditionIsConfirmed() {
        val swamp = testCatalog.printingsOf("Swamp").first()
        scan(swamp, exact = false)
        assertTrue(vm.ui.value.lastAdded!!.needsReview)
        assertEquals(1, store.summary(Currency.EUR).pendingReview)

        vm.confirmLast()
        waitUntil { store.summary(Currency.EUR).pendingReview == 0 }
        assertFalse(vm.ui.value.lastAdded!!.needsReview)
    }

    /** Deshacer quita solo la última y devuelve la carta a la lista de deseos. */
    @Test fun undoRemovesOnlyTheLastAndRestoresTheWish() {
        val bolt = testCatalog.printingsOf("Lightning Bolt").first()
        val sol = testCatalog.printingsOf("Sol Ring").first()
        store.addWish(sol, 1)
        scan(bolt)
        scan(sol)
        assertTrue(vm.ui.value.lastAdded!!.wished)
        assertTrue(store.wishlist(Currency.EUR).isEmpty())

        vm.undo()
        assertNull(vm.ui.value.lastAdded)
        waitUntil { groups().size == 1 }
        assertEquals("Lightning Bolt", groups().single().name)
        waitUntil { store.wishlist(Currency.EUR).isNotEmpty() }
        assertEquals(1, store.wishlist(Currency.EUR).single().quantity)
    }

    /** Lo escaneado va al mazo elegido en el escáner. */
    /** El contador de la sesión suma lo escaneado, resta lo deshecho y sigue las correcciones. */
    @Test fun sessionCountsScansAndUndo() {
        val bolt = testCatalog.printingsOf("Lightning Bolt").first()
        val sol = testCatalog.printingsOf("Sol Ring").first()
        scan(bolt)
        scan(sol)
        assertEquals(listOf("Sol Ring", "Lightning Bolt"), vm.ui.value.session.map { it.printing.name })
        vm.setLastCondition("LP")
        assertEquals("LP", vm.ui.value.session.first().condition)
        vm.undo()
        assertEquals(listOf("Lightning Bolt"), vm.ui.value.session.map { it.printing.name })
        vm.newSession()
        assertTrue(vm.ui.value.session.isEmpty())
        waitUntil { groups().size == 1 }
    }

    @Test fun scansGoToTheChosenDeck() {
        val deck = store.createDeck("Burn")
        vm.setScanDeck(deck)
        waitUntil { vm.ui.value.scanDeck?.id == deck }
        scan(testCatalog.printingsOf("Lightning Bolt").first())
        assertEquals(deck, groups().single().deckId)
    }

    private fun services(store: CollectionStore) = object : AppServices {
        override val catalog = CompletableDeferred(testCatalog)
        override val collection = store
        override val settings = Settings(MemoryPrefs())
        override val prices = PriceUpdater(store)
        override val englishExport = true
        override val files: PlatformFiles get() = fail("sin ficheros en las pruebas")
        override val cardPhotos = null
        override val testPhotos = null
        override val autoBackup = null
    }

    private object FakeFrame : ScanFrame {
        override val width = 10
        override val height = 14
        override fun jpeg(maxSide: Int, quality: Int) = ByteArray(0)
    }
}

/** Espera (hasta 5 s) a que se cumpla [condition]: lo que se guarda va en otro hilo. */
fun waitUntil(condition: () -> Boolean) {
    val end = System.currentTimeMillis() + 5_000
    while (!condition()) {
        if (System.currentTimeMillis() > end) fail("no se cumplió a tiempo")
        Thread.sleep(10)
    }
}
