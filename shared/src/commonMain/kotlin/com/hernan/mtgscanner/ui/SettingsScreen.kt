package com.hernan.mtgscanner.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.jetbrains.compose.resources.stringResource

/**
 * Ajustes: lo que antes estaba en el menú de los tres puntos de la colección, por temas
 * (tus datos, escáner y fotos, precios, la app) y con borrar todo al final, en rojo.
 */
@Composable
internal fun SettingsDialog(
    hasCards: Boolean,
    hasAutoBackup: Boolean,
    hasDriveSync: Boolean,
    hasCardPhotos: Boolean,
    hasTestPhotos: Boolean,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onBackup: () -> Unit,
    onAutoBackup: () -> Unit,
    onDriveSync: () -> Unit,
    onCardPhotos: () -> Unit,
    onTestPhotos: () -> Unit,
    onConditionPricing: () -> Unit,
    onPriceSource: () -> Unit,
    onAlerts: () -> Unit,
    onLanguage: () -> Unit,
    onFeedback: () -> Unit,
    onDeleteAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Dentro del diálogo no llegan los márgenes de las barras del sistema: se miden fuera.
    val bottomBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // Siete toques en el título activan o quitan las funciones en pruebas (ver Settings.labs).
    val settings = LocalServices.current.settings
    val labs by settings.labs.collectAsState()
    var taps by remember { mutableIntStateOf(0) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(bottom = bottomBar).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.close)) }
                    Text(stringResource(Res.string.settings), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable(interactionSource = null, indication = null) {
                            if (++taps >= 7) { taps = 0; settings.setLabs(!labs) }
                        })
                }
                if (labs) Text(stringResource(Res.string.labs_on), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp))

                SectionTitle(stringResource(Res.string.settings_data))
                Item(AppIcons.Upload, stringResource(Res.string.import_cards), onImport)
                if (hasCards) Item(Icons.Default.Share, stringResource(Res.string.export_share), onExport)
                Item(AppIcons.Save, stringResource(Res.string.save_backup), onBackup)
                if (hasAutoBackup) Item(AppIcons.Backup, stringResource(Res.string.auto_backup_menu), onAutoBackup)
                if (hasDriveSync) Item(AppIcons.Cloud, stringResource(Res.string.drive_title), onDriveSync)

                if (hasCardPhotos || hasTestPhotos) {
                    SectionTitle(stringResource(Res.string.settings_scanner))
                    if (hasCardPhotos) Item(AppIcons.Photo, stringResource(Res.string.card_photos_menu), onCardPhotos)
                    if (hasTestPhotos) Item(Icons.Default.Build, stringResource(Res.string.test_photos_menu), onTestPhotos)
                }

                SectionTitle(stringResource(Res.string.prices_short))
                Item(AppIcons.Euro, stringResource(Res.string.price_source_menu), onPriceSource)
                Item(AppIcons.Sell, stringResource(Res.string.condition_pricing_menu), onConditionPricing)
                Item(AppIcons.Notifications, stringResource(Res.string.alerts_menu), onAlerts)

                SectionTitle(stringResource(Res.string.settings_app))
                Item(AppIcons.Translate, stringResource(Res.string.language_menu), onLanguage)
                Item(Icons.Default.Email, stringResource(Res.string.feedback_menu), onFeedback)

                if (hasCards) {
                    HorizontalDivider(Modifier.padding(top = 16.dp))
                    Item(Icons.Default.Delete, stringResource(Res.string.delete_all_menu), onDeleteAll, MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 4.dp))
}

/** Una fila de ajustes: icono y texto (sin los "…" de cuando eran un menú). */
@Composable
private fun Item(icon: ImageVector, text: String, onClick: () -> Unit, color: Color = Color.Unspecified) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp),
            tint = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else color)
        Text(text.removeSuffix("…"), style = MaterialTheme.typography.bodyLarge, color = color,
            modifier = Modifier.padding(start = 20.dp))
    }
}
