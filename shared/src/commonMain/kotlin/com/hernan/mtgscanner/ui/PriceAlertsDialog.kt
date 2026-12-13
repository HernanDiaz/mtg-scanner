package com.hernan.mtgscanner.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource

/**
 * Ajustes → Alertas de precio: avisar si una carta de la colección sube o baja mucho en
 * una semana. Los precios objetivo de la lista de deseos se ponen en cada carta (campana).
 */
@Composable
fun PriceAlertsDialog(
    moverAlerts: Boolean,
    threshold: Int,
    onMoverAlerts: (Boolean) -> Unit,
    onThreshold: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val askPermission = rememberNotificationPermission()
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(AppIcons.Notifications, null) },
        title = { Text(stringResource(Res.string.alerts_menu)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val toggle = { on: Boolean -> onMoverAlerts(on); if (on) askPermission() }
                Row(Modifier.toggleable(value = moverAlerts, role = Role.Switch, onValueChange = toggle),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.mover_alerts_label), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    Switch(checked = moverAlerts, onCheckedChange = null)
                }
                Text(stringResource(Res.string.mover_alerts_explain, threshold), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (moverAlerts) {
                    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(10, 20, 30, 50).forEach { p ->
                            FilterChip(selected = threshold == p, onClick = { onThreshold(p) }, label = { Text("$p %") })
                        }
                    }
                }
                Text(stringResource(Res.string.wish_alerts_explain), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 16.dp))
                Text(stringResource(if (isIos) Res.string.alerts_when_ios else Res.string.alerts_when_android),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}
