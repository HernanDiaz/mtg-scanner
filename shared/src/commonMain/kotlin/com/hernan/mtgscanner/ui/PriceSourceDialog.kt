package com.hernan.mtgscanner.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hernan.mtgscanner.data.Currency
import com.hernan.mtgscanner.data.PriceKind
import org.jetbrains.compose.resources.stringResource

/**
 * Ajustes → Moneda y precio: euros (Cardmarket) o dólares (TCGplayer) y, en euros, qué
 * precio de Cardmarket se usa. Antes estaba al final de la fila de filtros y no se encontraba.
 */
@Composable
fun PriceSourceDialog(
    currency: Currency,
    kind: PriceKind,
    onCurrency: (Currency) -> Unit,
    onKind: (PriceKind) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.price_source_menu)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(Res.string.price_source_currency), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                Currency.entries.forEach { c ->
                    Choice(
                        selected = c == currency,
                        title = stringResource(if (c == Currency.EUR) Res.string.currency_eur else Res.string.currency_usd),
                        onClick = { onCurrency(c) },
                    )
                }
                if (currency == Currency.EUR) {
                    Text(stringResource(Res.string.price_source_kind), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp))
                    PriceKind.entries.forEach { k ->
                        Choice(k == kind, stringResource(k.label), stringResource(k.description), onClick = { onKind(k) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}

@Composable
private fun Choice(selected: Boolean, title: String, detail: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 8.dp)) {
            Text(title, fontWeight = if (selected) FontWeight.Bold else null)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
