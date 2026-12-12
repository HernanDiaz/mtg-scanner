package com.hernan.mtgscanner

import com.hernan.mtgscanner.data.CollectionGroup
import com.hernan.mtgscanner.data.CollectionStore
import com.hernan.mtgscanner.ui.cardRows
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** La lista de la colección: una fila por carta (impresión) con sus grupos dentro. */
class CardRowsTest {
    private fun g(card: String, qty: Int, price: Double?, condition: String = "NM", review: Boolean = false) = CollectionGroup(
        cardId = card, name = card, setCode = "x", collectorNumber = "1", foil = false, condition = condition, lang = "en",
        quantity = qty, needsReview = review, unitPrice = price, lastEntryId = 0,
    )

    @Test fun groupsOfTheSameCardMakeOneRow() {
        // Como llegan de la base de datos (recientes primero): a, b, a.
        val rows = cardRows(listOf(g("a", 15, 1.0), g("b", 1, 5.0), g("a", 5, 0.5, "LP", review = true)), CollectionStore.Sort.RECENT)
        assertEquals(listOf("a", "b"), rows.map { it.cardId })
        val a = rows[0]
        assertEquals(20, a.quantity)
        assertEquals(15 * 1.0 + 5 * 0.5, a.value!!, 1e-9)
        assertTrue(a.needsReview)
        assertFalse(rows[1].needsReview)
    }

    @Test fun byValueUsesTheTotalOfAllCopies() {
        // b vale más por copia, pero a suma más entre sus dos grupos.
        val rows = cardRows(listOf(g("b", 1, 5.0), g("a", 4, 1.0), g("a", 4, 1.0, "EX")), CollectionStore.Sort.VALUE)
        assertEquals(listOf("a", "b"), rows.map { it.cardId })
    }

    @Test fun noPriceIsNullValue() {
        assertNull(cardRows(listOf(g("a", 2, null)), CollectionStore.Sort.NAME).single().value)
    }
}
