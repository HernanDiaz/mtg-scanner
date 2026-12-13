package com.hernan.mtgscanner.data

import kotlin.math.abs

/**
 * Alertas de precio, tras cada actualización de precios:
 *  - una carta de la lista de deseos llega a su precio objetivo (o por debajo);
 *  - con la opción activada, una carta de la colección sube o baja más de un
 *    porcentaje en la última semana (y al menos [MIN_CHANGE] en dinero, para no
 *    avisar de cartas de céntimos).
 * Cada aviso se guarda (pestaña Valor) y no se repite: el de precio objetivo hasta que
 * la carta vuelva a subir, y el de subida o bajada en una semana.
 */
object PriceAlerts {
    const val TARGET = "TARGET"
    const val RISE = "RISE"
    const val DROP = "DROP"

    /** Cambio mínimo, en euros o dólares, para avisar de una subida o bajada. */
    const val MIN_CHANGE = 1.0

    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** ¿Hace falta comprobar precios (hay algún aviso pedido)? */
    fun wanted(store: CollectionStore, settings: Settings): Boolean = settings.moverAlerts.value || store.hasWishTargets()

    /** Comprueba los avisos con los precios guardados, los registra y los devuelve. */
    fun check(store: CollectionStore, settings: Settings, now: Long = nowMillis()): List<CollectionStore.AlertEntry> {
        val currency = settings.currency.value
        val kind = settings.priceKind.value
        val today = localDay(now)
        val out = mutableListOf<CollectionStore.AlertEntry>()

        for (w in store.wishlist(currency, kind)) {
            val target = w.target ?: continue
            val price = w.unitPrice ?: continue
            if (price <= target && !w.targetHit) {
                out += CollectionStore.AlertEntry(today, TARGET, w.cardId, w.name, target, price, currency)
                store.setWishTargetHit(w.name, true)
            } else if (price > target && w.targetHit) {
                store.setWishTargetHit(w.name, false)
            }
        }

        if (settings.moverAlerts.value) {
            val since = localDay(now - 7 * DAY_MS)
            val threshold = settings.moverThreshold.value
            val recent = store.alertsSince(since).filter { it.kind != TARGET }.map { it.cardId }.toSet()
            store.movers(currency, kind, since).distinctBy { it.cardId }.forEach { m ->
                if (m.cardId in recent || m.before <= 0) return@forEach
                val percent = abs(m.change) / m.before * 100
                if (percent >= threshold && abs(m.change) >= MIN_CHANGE) {
                    out += CollectionStore.AlertEntry(today, if (m.change > 0) RISE else DROP, m.cardId, m.name, m.before, m.now, currency)
                }
            }
        }
        out.forEach(store::logAlert)
        return out
    }

    /** Porcentaje de cambio de un aviso de subida o bajada ("+25"). */
    fun percent(a: CollectionStore.AlertEntry): Int? = a.before?.takeIf { it > 0 }?.let { ((a.now - it) / it * 100).toInt() }
}
