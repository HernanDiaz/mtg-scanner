package com.hernan.mtgscanner.ui

import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource

/**
 * La app: escanear, colección, su valor y lista de deseos. El escáner es de cada plataforma
 * (cámara y OCR propios); el resto es común.
 */
@Composable
fun MtgScannerApp(services: AppServices, scanner: @Composable () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Atrás desde otra pestaña vuelve al escáner (como en otras apps), no cierra la app.
    PlatformBackHandler(enabled = tab != 0) { tab = 0 }
    // Idioma elegido en la app (o el del móvil): al cambiarlo se vuelve a componer todo.
    val language by services.settings.appLanguage.collectAsState()
    // Pestaña de carpeta: en pruebas, solo si se activaron las funciones en pruebas (ver Settings.labs).
    val labs by services.settings.labs.collectAsState()
    if (!labs && tab == 4) tab = 0
    CompositionLocalProvider(LocalServices provides services, LocalAppLocale provides language) {
        key(language) {
        MaterialTheme(colorScheme = darkColorScheme()) {
            val snackbar = androidx.compose.runtime.remember { androidx.compose.material3.SnackbarHostState() }
            services.driveSync?.let { sync ->
                // Al abrir la app (o volver a ella) y al dejarla: subir o bajar la copia de Drive.
                androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_START) { sync.syncSoon() }
                androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { sync.syncSoon() }
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                DriveSyncPrompts(sync, onNotice = { text -> scope.launch { snackbar.showSnackbar(text) } })
            }
            Scaffold(
                snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) },
                bottomBar = {
                    NavigationBar {
                        NavigationBarItem(
                            selected = tab == 0, onClick = { tab = 0 },
                            icon = { Icon(Icons.Default.Search, null) },
                            label = { Text(stringResource(Res.string.tab_scan)) },
                        )
                        NavigationBarItem(
                            selected = tab == 1, onClick = { tab = 1 },
                            icon = { Icon(Icons.AutoMirrored.Filled.List, null) },
                            label = { Text(stringResource(Res.string.tab_collection)) },
                        )
                        NavigationBarItem(
                            selected = tab == 2, onClick = { tab = 2 },
                            icon = { Icon(AppIcons.ShowChart, null) },
                            label = { Text(stringResource(Res.string.tab_value)) },
                        )
                        NavigationBarItem(
                            selected = tab == 3, onClick = { tab = 3 },
                            icon = { Icon(Icons.Default.Favorite, null) },
                            label = { Text(stringResource(Res.string.tab_wishlist)) },
                        )
                        if (labs) NavigationBarItem(
                            selected = tab == 4, onClick = { tab = 4 },
                            icon = { Icon(AppIcons.Photo, null) },
                            label = { Text(stringResource(Res.string.binder_tab)) },
                        )
                    }
                },
            ) { padding ->
                Box(Modifier.padding(padding)) {
                    when (tab) {
                        0 -> scanner()
                        1 -> CollectionScreen(onOpenValue = { tab = 2 }, onOpenScan = { tab = 0 })
                        2 -> ValueScreen(onOpenCollection = { tab = 1 })
                        3 -> WishlistScreen()
                        else -> BinderScreen()
                    }
                }
            }
        }
        }
    }
}
