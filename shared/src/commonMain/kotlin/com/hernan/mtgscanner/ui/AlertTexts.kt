package com.hernan.mtgscanner.ui

import androidx.compose.runtime.Composable
import com.hernan.mtgscanner.data.CollectionStore
import com.hernan.mtgscanner.data.PriceAlerts
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** "Ragavan: 45,00 € (tu objetivo: 50,00 €)" / "Ragavan ha subido un 25 %: 40,00 € → 50,00 €". */
suspend fun alertText(a: CollectionStore.AlertEntry): String {
    val now = formatPrice(a.now, a.currency)
    val before = formatPrice(a.before, a.currency)
    return when (a.kind) {
        PriceAlerts.TARGET -> getString(Res.string.alert_target, a.name, now, before)
        PriceAlerts.RISE -> getString(Res.string.alert_rise, a.name, PriceAlerts.percent(a) ?: 0, before, now)
        else -> getString(Res.string.alert_drop, a.name, -(PriceAlerts.percent(a) ?: 0), before, now)
    }
}

@Composable
fun alertLine(a: CollectionStore.AlertEntry): String {
    val now = formatPrice(a.now, a.currency)
    val before = formatPrice(a.before, a.currency)
    return when (a.kind) {
        PriceAlerts.TARGET -> stringResource(Res.string.alert_target, a.name, now, before)
        PriceAlerts.RISE -> stringResource(Res.string.alert_rise, a.name, PriceAlerts.percent(a) ?: 0, before, now)
        else -> stringResource(Res.string.alert_drop, a.name, -(PriceAlerts.percent(a) ?: 0), before, now)
    }
}

/** Título de la notificación: "Alerta de precio" o "3 alertas de precio". */
suspend fun alertTitle(count: Int): String =
    if (count == 1) getString(Res.string.alert_title_one) else getString(Res.string.alert_title_many, count)
