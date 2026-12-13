package com.hernan.mtgscanner.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hernan.mtgscanner.data.DriveSync
import com.hernan.mtgscanner.data.DriveSync.Outcome
import com.hernan.mtgscanner.data.formatDateTime
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Ajustes → Copia en Google Drive: conectar la cuenta, sincronizar ahora y desconectar. */
@Composable
fun DriveSyncDialog(sync: DriveSync, onDismiss: () -> Unit) {
    val state by sync.state.collectAsState()
    val scope = rememberCoroutineScope()
    var signInError by remember { mutableStateOf<String?>(null) }
    var connecting by remember { mutableStateOf(false) }
    var disconnecting by remember { mutableStateOf(false) }
    var disconnectFailed by remember { mutableStateOf(false) }
    val signIn = rememberDriveSignIn { error ->
        when (error) {
            null -> scope.launch { sync.connected(); connecting = false }
            else -> { connecting = false; signInError = error.takeIf { it.isNotEmpty() } }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(AppIcons.Cloud, null) },
        title = { Text(stringResource(Res.string.drive_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!state.connected) {
                    Text(stringResource(Res.string.drive_explain))
                    Text(stringResource(Res.string.drive_privacy), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    signInError?.let {
                        Text(stringResource(Res.string.drive_sign_in_failed, it), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { signInError = null; connecting = true; signIn() }, enabled = !connecting) {
                            Text(stringResource(Res.string.drive_connect))
                        }
                        if (connecting) CircularProgressIndicator(Modifier.padding(start = 12.dp).size(24.dp))
                    }
                } else {
                    Text(stringResource(Res.string.drive_connected, state.account ?: "Google"), fontWeight = FontWeight.Bold)
                    Text(stringResource(Res.string.drive_auto), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        state.lastSync?.let { stringResource(Res.string.drive_last_sync, formatDateTime(it)) }
                            ?: stringResource(Res.string.drive_never),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (disconnectFailed) Text(stringResource(Res.string.drive_failed), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                    outcomeText(state.last)?.let { (text, error) ->
                        Text(text, style = MaterialTheme.typography.bodySmall,
                            color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { scope.launch { sync.sync() } }, enabled = !state.running) {
                            Text(stringResource(Res.string.drive_sync_now))
                        }
                        if (state.running) CircularProgressIndicator(Modifier.size(24.dp))
                    }
                    OutlinedButton(onClick = { disconnecting = true }, enabled = !state.running) {
                        Text(stringResource(Res.string.drive_disconnect))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
    if (disconnecting) DisconnectDialog(onConfirm = { deleteRemote ->
        disconnecting = false
        scope.launch { disconnectFailed = !sync.disconnect(deleteRemote) }
    }, onDismiss = { disconnecting = false })
}

@Composable
private fun DisconnectDialog(onConfirm: (deleteRemote: Boolean) -> Unit, onDismiss: () -> Unit) {
    var delete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.drive_disconnect)) },
        text = {
            Column {
                Text(stringResource(Res.string.drive_disconnect_explain))
                Row(Modifier.padding(top = 8.dp).toggleable(delete, role = Role.Checkbox) { delete = it },
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = delete, onCheckedChange = null)
                    Text(stringResource(Res.string.drive_delete_copy), Modifier.padding(start = 8.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(delete) }) { Text(stringResource(Res.string.drive_disconnect)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** Qué pasó en la última sincronización (y si es un error). */
@Composable
private fun outcomeText(o: Outcome?): Pair<String, Boolean>? = when (o) {
    is Outcome.Downloaded -> stringResource(Res.string.drive_downloaded, o.device) to false
    Outcome.Uploaded -> stringResource(Res.string.drive_uploaded) to false
    Outcome.UpToDate -> stringResource(Res.string.drive_up_to_date) to false
    Outcome.TooNew -> stringResource(Res.string.drive_too_new) to true
    is Outcome.Failed -> stringResource(Res.string.drive_failed) to true
    else -> null
}

/**
 * Lo que la sincronización tiene que preguntar o contar estando en cualquier pantalla: qué
 * copia se queda si han cambiado las dos, y que se ha bajado la de otro móvil.
 */
@Composable
fun DriveSyncPrompts(sync: DriveSync, onNotice: (String) -> Unit) {
    val state by sync.state.collectAsState()
    val scope = rememberCoroutineScope()
    val downloaded = stringResource(Res.string.drive_downloaded, "%DEVICE%")
    val tooNew = stringResource(Res.string.drive_too_new)
    androidx.compose.runtime.LaunchedEffect(sync) {
        sync.notices.collect { o ->
            when (o) {
                is Outcome.Downloaded -> onNotice(downloaded.replace("%DEVICE%", o.device))
                Outcome.TooNew -> onNotice(tooNew)
                else -> {}
            }
        }
    }
    val conflict = state.conflict ?: return
    AlertDialog(
        onDismissRequest = { sync.postponeConflict() },
        icon = { Icon(AppIcons.Cloud, null) },
        title = { Text(stringResource(Res.string.drive_conflict_title)) },
        text = {
            Text(stringResource(Res.string.drive_conflict_explain, conflict.device, formatDateTime(conflict.savedAt), conflict.cards))
        },
        confirmButton = {
            TextButton(onClick = { scope.launch { sync.resolve(useRemote = true) } }) { Text(stringResource(Res.string.drive_use_remote)) }
        },
        dismissButton = {
            TextButton(onClick = { scope.launch { sync.resolve(useRemote = false) } }) { Text(stringResource(Res.string.drive_keep_local)) }
        },
    )
}
