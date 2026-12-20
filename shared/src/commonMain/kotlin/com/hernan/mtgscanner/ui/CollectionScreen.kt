package com.hernan.mtgscanner.ui

import org.jetbrains.compose.resources.StringResource
import com.hernan.mtgscanner.data.CollectionGroup
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.ContentScale
import okio.Path.Companion.toPath
import coil3.compose.AsyncImage
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.hernan.mtgscanner.data.CONDITIONS
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hernan.mtgscanner.data.CardPrinting
import com.hernan.mtgscanner.data.CollectionExport
import com.hernan.mtgscanner.data.CollectionFilter
import com.hernan.mtgscanner.data.CollectionStore
import com.hernan.mtgscanner.data.Legality
import com.hernan.mtgscanner.data.Currency
import com.hernan.mtgscanner.data.PriceKind
import com.hernan.mtgscanner.data.fixed
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.hernan.mtgscanner.data.AutoBackupState
import com.hernan.mtgscanner.data.nfkd
import org.jetbrains.compose.resources.getString

private val REVIEW_COLOR = Color(0xFFFFB74D)

/** Idiomas que se pueden asignar a una carta de la colección: los más comunes, a la vista. */
private val LANGUAGES = listOf("en", "es", "fr", "de", "it", "pt")
/** Los demás en que se imprimen cartas, en un desplegable ("Otro idioma"). */
private val MORE_LANGUAGES = listOf("ja", "ko", "ru", "zhs", "zht")

/**
 * Elegir el idioma de una carta: seis chips y "Otro idioma" con el resto (con todos a la
 * vista ocuparían tres filas encima de la lista de ediciones).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanguageChips(lang: String, onChange: (String) -> Unit, spacing: Dp = 8.dp) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing)) {
        LANGUAGES.forEach { code ->
            FilterChip(selected = lang == code, onClick = { onChange(code) }, label = { Text(languageName(code)) })
        }
        Box {
            var open by remember { mutableStateOf(false) }
            val other = lang.takeIf { it !in LANGUAGES }
            FilterChip(
                selected = other != null, onClick = { open = true },
                label = { Text(if (other != null) languageName(other) else stringResource(Res.string.other_language)) },
                trailingIcon = { Icon(Icons.Default.ArrowDropDown, null, Modifier.size(18.dp)) },
            )
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                MORE_LANGUAGES.forEach { code ->
                    DropdownMenuItem(text = { Text(languageName(code)) }, onClick = { open = false; onChange(code) })
                }
            }
        }
    }
}

private val SORTS = listOf(
    CollectionStore.Sort.RECENT to Res.string.sort_recent,
    CollectionStore.Sort.VALUE to Res.string.sort_value,
    CollectionStore.Sort.NAME to Res.string.sort_name,
)

@Composable
fun CollectionScreen(
    vm: CollectionViewModel = LocalServices.current.let { s -> viewModel { CollectionViewModel(s) } },
    /** Ir a la pestaña Valor. */
    onOpenValue: () -> Unit = {},
    /** Ir al escáner (desde la guía de la colección vacía). */
    onOpenScan: () -> Unit = {},
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    /** Fila abierta en el selector de edición; [reviewing]: al terminar, pasar a la siguiente pendiente. */
    var editing by remember { mutableStateOf<CollectionGroup?>(null) }
    var reviewing by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<CollectionGroup?>(null) }
    /** Carta (impresión) abierta en la ficha. */
    var viewing by remember { mutableStateOf<String?>(null) }
    /** Grupo de la ficha que se está editando, y si su edición existe en normal y en foil. */
    var editingCopies by remember { mutableStateOf<CollectionGroup?>(null) }
    var editingBothFinishes by remember { mutableStateOf(true) }
    /** Copia ya elegida al abrir la edición (se tocó su foto en la ficha). */
    var editingPhotoEntry by remember { mutableStateOf<Long?>(null) }
    /** Cambiar la edición de unas copias de un grupo (desde la edición de copias). */
    var copiesEdition by remember { mutableStateOf<CopiesPick?>(null) }
    /** Diálogo de nombre de mazo: crear (id null) o renombrar. */
    var deckDialog by remember { mutableStateOf<Pair<Long?, String>?>(null) }
    var deletingDeck by remember { mutableStateOf<CollectionStore.Deck?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    /** El panel de filtros (mazos, colores, formato, orden...) a la vista. */
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var showConditionPricing by remember { mutableStateOf(false) }
    var showPriceSource by remember { mutableStateOf(false) }
    var showAlerts by remember { mutableStateOf(false) }
    var deckListFor by remember { mutableStateOf<CollectionStore.Deck?>(null) }
    var showDriveSync by remember { mutableStateOf(false) }
    val driveSync = LocalServices.current.driveSync
    var showLanguage by remember { mutableStateOf(false) }
    var showAutoBackup by remember { mutableStateOf(false) }
    var showTestPhotos by remember { mutableStateOf(false) }
    var showCardPhotos by remember { mutableStateOf(false) }
    /** Hay fotos de cartas: la exportación ofrece el zip con ellas. */
    var photoCount by remember { mutableStateOf(0) }
    LaunchedEffect(exporting) { if (exporting) photoCount = vm.cardPhotosInfo().first }
    /** Filas seleccionadas (por su carta); vacío = sin modo selección. */
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var confirmDelete by remember { mutableStateOf<List<CollectionGroup>?>(null) }
    /** El borrado es el de Ajustes: toda la colección, no lo que se ve. */
    var deletingAll by remember { mutableStateOf(false) }
    var movingMany by remember { mutableStateOf<List<CollectionGroup>?>(null) }
    val autoBackup by vm.autoBackup.collectAsStateWithLifecycle()
    val autoBackupLauncher = rememberCreateDocument("text/csv") { uri -> vm.enableAutoBackup(uri) }
    val autoBackupPhotosLauncher = rememberCreateDocument("application/zip") { uri -> vm.enableAutoBackupPhotos(uri) }
    val conditionPricing by vm.conditionPricing.collectAsStateWithLifecycle()
    val conditionFactors by vm.conditionFactors.collectAsStateWithLifecycle()
    var importing by remember { mutableStateOf<ImportPreview?>(null) }
    var readingFile by remember { mutableStateOf(false) }
    val backupLauncher = rememberCreateDocument("text/csv") { uri -> vm.writeBackup(uri) }
    val backupPrefix = stringResource(Res.string.backup_file_prefix)
    val importLauncher = rememberOpenDocument { uri ->
        scope.launch {
            readingFile = true
            runCatching { vm.readImport(uri) }
                .onSuccess { importing = it }
                .onFailure { vm.showMessage(getString(Res.string.read_failed, it.message.orEmpty())) }
            readingFile = false
        }
    }
    val currentDeck = ui.decks.firstOrNull { it.id == ui.filter.deckId }
    val scopeLabel = ui.scopeLabel()

    fun openNext(next: CollectionGroup?) {
        editing = if (reviewing) next else null
        if (next == null) reviewing = false
    }

    // El texto de la búsqueda vive aquí y el filtro lo sigue: si el campo mostrara el del estado
    // (que llega un instante después), en iPhone el cursor volvería atrás al escribir
    // ("sandra" -> "andras").
    var query by remember { mutableStateOf(ui.filter.query) }
    fun clearFilters() { query = ""; vm.clearFilters() }

    val selectedGroups = ui.cards.filter { it.cardId in selected }.flatMap { it.groups }
    PlatformBackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        if (selected.isNotEmpty()) {
            // Dos filas: cuántas hay (con sitio para leerlo entero) y las acciones, como botones.
            Surface(color = MaterialTheme.colorScheme.primaryContainer) {
                Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Default.Close, stringResource(Res.string.cancel)) }
                    Text(
                        stringResource(Res.string.selected_count, selectedGroups.size, cardsLabel(selectedGroups.sumOf { it.quantity })),
                        Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    )
                    TextButton(onClick = { selected = ui.cards.map { it.cardId }.toSet() }) { Text(stringResource(Res.string.select_all)) }
                }
                FlowRow(Modifier.padding(start = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box {
                        var open by remember { mutableStateOf(false) }
                        FilledTonalButton(onClick = { open = true }, enabled = selectedGroups.isNotEmpty()) {
                            Icon(AppIcons.Sell, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp))
                            Text(stringResource(Res.string.condition_label))
                        }
                        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                            Text(stringResource(Res.string.change_condition), style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                            CONDITIONS.forEach { c ->
                                DropdownMenuItem(text = { Text(c) }, onClick = {
                                    open = false
                                    vm.setConditionMany(selectedGroups, c)
                                    selected = emptySet()
                                })
                            }
                        }
                    }
                    FilledTonalButton(onClick = { movingMany = selectedGroups }, enabled = selectedGroups.isNotEmpty()) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp))
                        Text(stringResource(Res.string.move))
                    }
                    // Para cambio: marca todas; si ya lo estaban todas, las desmarca.
                    val allTrade = selectedGroups.isNotEmpty() && selectedGroups.all { it.forTrade }
                    FilledTonalButton(onClick = {
                        vm.setForTradeMany(selectedGroups, !allTrade)
                        selected = emptySet()
                    }, enabled = selectedGroups.isNotEmpty()) {
                        Icon(AppIcons.SwapHoriz, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp))
                        Text(stringResource(if (allTrade) Res.string.not_for_trade else Res.string.for_trade))
                    }
                    Button(
                        onClick = { confirmDelete = selectedGroups; deletingAll = false }, enabled = selectedGroups.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Default.Delete, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp))
                        Text(stringResource(Res.string.delete))
                    }
                }
                }
            }
        }
        Surface(tonalElevation = 2.dp) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("$scopeLabel · ${cardsLabel(ui.summary.cards)}", style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(formatPrice(ui.summary.total, ui.currency),
                            style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    }
                    if (readingFile) CircularProgressIndicator(Modifier.size(24.dp).padding(2.dp))
                    IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.Settings, stringResource(Res.string.settings)) }
                }
                // Con la colección vacía sobran (no hay nada que ver, buscar ni filtrar): solo la guía.
                val emptyCollection = ui.loaded && ui.summary.cards == 0 && ui.pendingTotal == 0 && ui.filter == CollectionFilter()
                if (!emptyCollection) {
                // Valor: sus estadísticas (pestaña Valor) y actualizar los precios.
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = onOpenValue) {
                        Icon(AppIcons.ShowChart, null, Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(Res.string.see_stats))
                    }
                    if (ui.updatingPrices) {
                        CircularProgressIndicator(Modifier.size(24.dp).padding(2.dp))
                    } else {
                        OutlinedButton(onClick = { vm.updatePrices() }) {
                            Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text(stringResource(Res.string.prices_short))
                        }
                    }
                }
                if (ui.pendingTotal > 0) {
                    Button(
                        onClick = {
                            scope.launch {
                                reviewing = true
                                openNext(vm.firstPending())
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    ) { Text(stringResource(Res.string.review_editions, ui.pendingTotal)) }
                }

                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                TextInput(
                    value = query, onValueChange = { query = it; vm.setQuery(it) }, singleLine = true,
                    placeholder = { Text(stringResource(Res.string.search_collection), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = ""; vm.setQuery("") }) { Icon(Icons.Default.Close, stringResource(Res.string.clear)) }
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                    // Mazos, colores, formato, cambio y orden: se muestran u ocultan con este botón.
                    val active = listOf(ui.filter.deckId != null, ui.filter.colors.isNotEmpty(), ui.filter.onlyPending, ui.filter.format != null, ui.filter.forTrade).count { it }
                    val filtersLabel = stringResource(Res.string.filters) + if (active > 0) " ($active)" else ""
                    if (showFilters || active > 0) {
                        FilledTonalButton(onClick = { showFilters = !showFilters }, modifier = Modifier.padding(start = 8.dp)) {
                            Icon(if (showFilters) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, Modifier.size(18.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(filtersLabel)
                        }
                    } else {
                        OutlinedButton(onClick = { showFilters = true }, modifier = Modifier.padding(start = 8.dp)) {
                            Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(18.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(filtersLabel)
                        }
                    }
                }
                if (showFilters) {
                // Mazos
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(selected = ui.filter.deckId == null, onClick = { vm.showDeck(null) }, label = { Text(stringResource(Res.string.all_cards)) })
                    ui.decks.forEach { d ->
                        FilterChip(selected = ui.filter.deckId == d.id, onClick = { vm.showDeck(d.id) },
                            label = { Text(stringResource(Res.string.deck_with_count, d.name, d.cards)) })
                    }
                    if (ui.decks.isNotEmpty()) {
                        FilterChip(selected = ui.filter.deckId == CollectionStore.NO_DECK,
                            onClick = { vm.showDeck(CollectionStore.NO_DECK) }, label = { Text(stringResource(Res.string.no_deck)) })
                    }
                    FilterChip(selected = false, onClick = { deckDialog = null to "" },
                        leadingIcon = { Icon(Icons.Default.Add, null, Modifier.size(18.dp)) }, label = { Text(stringResource(Res.string.deck_add)) })
                }
                currentDeck?.let { d ->
                    DeckLegality(ui.deckFormats)
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { deckListFor = d }) {
                            Icon(Icons.AutoMirrored.Filled.List, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp))
                            Text(stringResource(Res.string.decklist_button))
                        }
                        OutlinedButton(onClick = { deckDialog = d.id to d.name }) {
                            Icon(Icons.Default.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp))
                            Text(stringResource(Res.string.rename_deck))
                        }
                        OutlinedButton(onClick = { deletingDeck = d }, border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)) {
                            Icon(Icons.Default.Delete, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error); Spacer(Modifier.size(6.dp))
                            Text(stringResource(Res.string.delete_deck), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }

                // Colores
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    COLOR_NAMES.keys.forEach { c ->
                        ColorToggle(c, selected = c in ui.filter.colors, onClick = { vm.toggleColor(c) })
                    }
                }

                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = ui.filter.onlyPending, onClick = { vm.setOnlyPending(!ui.filter.onlyPending) },
                        label = { Text(stringResource(Res.string.pending_review)) },
                    )
                    FilterChip(
                        selected = ui.filter.forTrade, onClick = { vm.setForTradeFilter(!ui.filter.forTrade) },
                        leadingIcon = { Icon(AppIcons.SwapHoriz, null, Modifier.size(18.dp)) },
                        label = { Text(stringResource(Res.string.for_trade)) },
                    )
                    Box {
                        var open by remember { mutableStateOf(false) }
                        FilterChip(selected = ui.filter.format != null, onClick = { open = true },
                            label = {
                                Text(stringResource(Res.string.format_label,
                                    ui.filter.format?.let(Legality::displayName) ?: stringResource(Res.string.all_formats)))
                            })
                        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                            DropdownMenuItem(text = { Text(stringResource(Res.string.all_formats)) },
                                onClick = { open = false; vm.setFormat(null) })
                            Legality.FORMATS.forEach { f ->
                                DropdownMenuItem(text = { Text(Legality.displayName(f)) }, onClick = { open = false; vm.setFormat(f) })
                            }
                        }
                    }
                    SORTS.forEach { (sort, label) ->
                        FilterChip(selected = ui.sort == sort, onClick = { vm.setSort(sort) }, label = { Text(stringResource(label)) })
                    }
                }
                // La lista de cambio se comparte como cualquier exportación de lo que se ve.
                if (ui.filter.forTrade && ui.groups.isNotEmpty()) {
                    OutlinedButton(onClick = { exporting = true }, modifier = Modifier.padding(top = 4.dp)) {
                        Icon(Icons.Default.Share, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp))
                        Text(stringResource(Res.string.share_trade_list))
                    }
                }
                }
                }
                ui.message?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(it, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        if (ui.canUndoDelete) TextButton(onClick = vm::undoDelete) { Text(stringResource(Res.string.undo)) }
                    }
                    LaunchedEffect(it) { delay(if (ui.canUndoDelete) 8000 else 4000); vm.clearMessage() }
                }
            }
        }

        if (ui.loaded && ui.groups.isEmpty()) {
            val onlyDeck = ui.filter.query.isEmpty() && !ui.filter.onlyPending && ui.filter.colors.isEmpty() && ui.filter.format == null &&
                !ui.filter.forTrade
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (ui.filter.deckId == null && onlyDeck) {
                    // Primera vez: cómo empezar.
                    WelcomeGuide(onScan = onOpenScan, onImport = importLauncher)
                } else {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val deckEmpty = currentDeck != null && onlyDeck
                        val onlyTrade = ui.filter.forTrade && ui.filter.query.isEmpty() && !ui.filter.onlyPending &&
                            ui.filter.colors.isEmpty() && ui.filter.format == null && ui.filter.deckId == null
                        Text(when {
                            deckEmpty -> stringResource(Res.string.empty_deck)
                            onlyTrade -> stringResource(Res.string.no_trade_cards)
                            else -> stringResource(Res.string.no_match)
                        })
                        // Sin resultados por los filtros o la búsqueda: quitarlos de una vez.
                        if (!deckEmpty) {
                            OutlinedButton(onClick = ::clearFilters, modifier = Modifier.padding(top = 12.dp)) {
                                Icon(Icons.Default.Close, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp))
                                Text(stringResource(Res.string.clear_filters))
                            }
                        }
                    }
                }
            }
        }
        // Abajo, sitio para que el botón de añadir no tape la última carta.
        // Si aparece otra carta arriba (añadida, editada, otro orden o filtro), la lista se quedaba
        // en la que era la primera y la nueva quedaba oculta encima, como si no estuviera: estando
        // arriba del todo, se vuelve arriba.
        val listState = rememberLazyListState()
        val firstKey = ui.cards.firstOrNull()?.cardId
        LaunchedEffect(firstKey) { if (listState.firstVisibleItemIndex <= 1) listState.scrollToItem(0) }
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 88.dp)) {
            items(ui.cards, key = { it.cardId }) { row ->
                val key = row.cardId
                val single = row.groups.singleOrNull()
                val deckIds = row.groups.map { it.deckId }.distinct()
                CardRowItem(
                    row, ui.currency,
                    deckName = if (ui.filter.deckId == null) deckIds.singleOrNull()?.let { id -> ui.decks.firstOrNull { it.id == id }?.name } else null,
                    selecting = selected.isNotEmpty(),
                    isSelected = key in selected,
                    onSelect = { selected = if (key in selected) selected - key else selected + key },
                    onClick = { viewing = row.cardId },
                    onEdit = single?.let { g -> { reviewing = false; editing = g } },
                    onMove = { if (single != null) moving = single else movingMany = row.groups },
                    onRemove = single?.let { g -> { vm.removeOne(g) } },
                )
                HorizontalDivider()
            }
        }
    }

    if (selected.isEmpty()) {
        ExtendedFloatingActionButton(
            onClick = { searching = true },
            icon = { Icon(Icons.Default.Add, null) },
            text = { Text(stringResource(Res.string.add_card)) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
    }

    viewing?.let { id ->
        val row = ui.cards.firstOrNull { it.cardId == id }
        if (row == null) {
            // Ya no quedan copias de esta edición a la vista (se quitaron o cambiaron de edición).
            LaunchedEffect(id) { viewing = null; editingCopies = null }
            return@let
        }
        var printing by remember(id) { mutableStateOf<CardPrinting?>(null) }
        LaunchedEffect(id) { printing = vm.printingOf(id) }
        printing?.let { p ->
            CardDetailDialog(
                printing = p, groups = row.groups,
                deckName = { d -> ui.decks.firstOrNull { it.id == d }?.name },
                currency = ui.currency,
                loadSheet = { vm.cardSheet(p.id, p.name, row.groups) },
                loadDetails = { vm.cardDetails(p.id) },
                onEditGroup = { g, entry -> editingCopies = g; editingPhotoEntry = entry; editingBothFinishes = p.hasFoil && p.hasNonfoil },
                onAddWish = { vm.addWish(p) },
                onAddCopy = { g -> vm.addCopy(p, g) },
                onReportWrong = { vm.reportWrong(row.groups.maxBy { it.lastEntryId }) },
                onDismiss = { viewing = null },
            )
        }
    }
    editingCopies?.let { g ->
        CopiesDialog(
            group = g, decks = ui.decks, foilChoice = editingBothFinishes, currency = ui.currency,
            loadPhotos = { vm.groupPhotos(g) }, initialChosen = editingPhotoEntry,
            onApply = { pick, change -> vm.editCopies(g, pick.count, change, pick.chosen); editingCopies = null },
            onEdition = { pick -> editingCopies = null; copiesEdition = pick },
            onRemove = { pick -> vm.deleteCopies(g, pick.count, pick.chosen); editingCopies = null },
            onDismiss = { editingCopies = null },
        )
    }
    copiesEdition?.let { pick ->
        val (group, count, chosen) = pick
        var lang by remember(group) { mutableStateOf(group.lang) }
        PrintingPicker(
            title = group.name,
            subtitle = cardsLabel(count),
            load = { vm.optionsFor(group.name, group.art) },
            photos = { vm.copiesPhotos(group, count, chosen) },
            currentId = group.cardId,
            currency = ui.currency,
            foil = group.foil,
            lang = lang,
            onLangChange = { lang = it },
            onConfirm = if (group.needsReview || lang != group.lang) {
                { vm.editCopies(group, count, CollectionStore.CopyChange(lang = lang, confirm = true), chosen); copiesEdition = null }
            } else null,
            onPick = { p -> vm.reassignCopies(group, count, p, lang, chosen); copiesEdition = null },
            onDismiss = { copiesEdition = null },
        )
    }
    editing?.let { group ->
        var lang by remember(group) { mutableStateOf(group.lang) }
        PrintingPicker(
            title = group.name,
            subtitle = if (reviewing) stringResource(Res.string.reviewing_left, ui.pendingTotal) else null,
            load = { vm.optionsFor(group.name, group.art) },
            photos = { vm.groupPhotos(group).map { it.path.toPath() } },
            currentId = group.cardId,
            currency = ui.currency,
            foil = group.foil,
            lang = lang,
            onLangChange = { vm.setLanguage(group.copy(lang = lang), it); lang = it },
            onConfirm = if (group.needsReview) {
                { scope.launch { openNext(vm.confirmAndNext(group.copy(lang = lang))) } }
            } else null,
            onPick = { p -> scope.launch { openNext(vm.reassignAndNext(group.copy(lang = lang), p)) } },
            onDismiss = { editing = null; reviewing = false },
        )
    }
    if (showSettings) {
        SettingsDialog(
            hasCards = ui.summary.cards > 0 || ui.groups.isNotEmpty(),
            hasAutoBackup = vm.hasAutoBackup, hasDriveSync = driveSync != null, hasCardPhotos = vm.hasCardPhotos, hasTestPhotos = vm.hasTestPhotos,
            onImport = { showSettings = false; importLauncher() },
            onExport = { showSettings = false; exporting = true },
            onBackup = { showSettings = false; backupLauncher(vm.backupFileName(backupPrefix)) },
            onAutoBackup = { showSettings = false; showAutoBackup = true },
            onDriveSync = { showSettings = false; showDriveSync = true },
            onCardPhotos = { showSettings = false; showCardPhotos = true },
            onTestPhotos = { showSettings = false; showTestPhotos = true },
            onConditionPricing = { showSettings = false; showConditionPricing = true },
            onPriceSource = { showSettings = false; showPriceSource = true },
            onAlerts = { showSettings = false; showAlerts = true },
            onLanguage = { showSettings = false; showLanguage = true },
            onFeedback = { showSettings = false; vm.sendFeedback() },
            onDeleteAll = { showSettings = false; scope.launch { deletingAll = true; confirmDelete = vm.allGroups() } },
            onDismiss = { showSettings = false },
        )
    }
    moving?.let { group ->
        MoveToDeckDialog(
            group = group, decks = ui.decks,
            onMove = { deckId, count -> vm.moveToDeck(group, deckId, count); moving = null },
            onCreateAndMove = { name, count ->
                scope.launch { vm.moveToDeck(group, vm.createDeckNow(name), count) }
                moving = null
            },
            onDismiss = { moving = null },
        )
    }
    deckDialog?.let { (id, initial) ->
        DeckNameDialog(
            title = stringResource(if (id == null) Res.string.new_deck else Res.string.rename_deck), initial = initial,
            onConfirm = { name -> if (id == null) vm.createDeck(name) else vm.renameDeck(id, name); deckDialog = null },
            onDismiss = { deckDialog = null },
        )
    }
    deletingDeck?.let { d ->
        AlertDialog(
            onDismissRequest = { deletingDeck = null },
            title = { Text(stringResource(Res.string.delete_deck_question, d.name)) },
            text = { Text(stringResource(Res.string.delete_deck_explain, cardsLabel(d.cards))) },
            confirmButton = { TextButton(onClick = { vm.deleteDeck(d.id); deletingDeck = null }) { Text(stringResource(Res.string.delete_deck)) } },
            dismissButton = { TextButton(onClick = { deletingDeck = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
    if (searching) {
        ManualAddDialog(vm, ui.currency, onDismiss = { searching = false })
    }
    if (showLanguage) LanguageDialog(onDismiss = { showLanguage = false })
    if (showDriveSync && driveSync != null) DriveSyncDialog(driveSync, onDismiss = { showDriveSync = false })
    deckListFor?.let { d -> DeckListDialog(vm, d, ui.currency, onDismiss = { deckListFor = null }) }
    if (showAlerts) {
        val moverAlerts by vm.moverAlerts.collectAsStateWithLifecycle()
        val threshold by vm.moverThreshold.collectAsStateWithLifecycle()
        PriceAlertsDialog(moverAlerts, threshold, onMoverAlerts = vm::setMoverAlerts, onThreshold = vm::setMoverThreshold,
            onDismiss = { showAlerts = false })
    }
    if (showPriceSource) {
        PriceSourceDialog(
            currency = ui.currency, kind = ui.priceKind,
            onCurrency = vm::setCurrency, onKind = vm::setPriceKind,
            onDismiss = { showPriceSource = false },
        )
    }
    if (showConditionPricing) {
        ConditionPricingDialog(
            enabled = conditionPricing, factors = conditionFactors,
            onEnabled = vm::setConditionPricing, onFactor = vm::setConditionFactor, onReset = vm::resetConditionFactors,
            onDismiss = { showConditionPricing = false },
        )
    }
    if (showAutoBackup) {
        AutoBackupDialog(
            state = autoBackup,
            onChooseFile = { autoBackupLauncher(AutoBackupState.FILE_NAME) },
            onBackupNow = vm::autoBackupNow,
            onDisable = vm::disableAutoBackup,
            onPhotos = { on -> if (on) autoBackupPhotosLauncher(AutoBackupState.PHOTOS_FILE_NAME) else vm.disableAutoBackupPhotos() },
            onDismiss = { showAutoBackup = false },
        )
    }
    confirmDelete?.let { targets ->
        val cards = cardsLabel(targets.sumOf { it.quantity })
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = {
                Text(if (deletingAll) stringResource(Res.string.delete_all_title) else stringResource(Res.string.delete_question, cards))
            },
            text = {
                Text(if (deletingAll) stringResource(Res.string.delete_all_explain, cards) else stringResource(Res.string.delete_explain, scopeLabel))
            },
            confirmButton = {
                Button(onClick = { vm.deleteGroups(targets); confirmDelete = null; selected = emptySet() },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                    Text(stringResource(Res.string.delete))
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
    movingMany?.let { targets ->
        MoveManyDialog(
            count = targets.sumOf { it.quantity }, decks = ui.decks, anyInDeck = targets.any { it.deckId != null },
            onMove = { deckId, newName -> vm.moveGroups(targets, deckId, newName); movingMany = null; selected = emptySet() },
            onDismiss = { movingMany = null },
        )
    }
    if (showTestPhotos) {
        val enabled by vm.testPhotosEnabled.collectAsStateWithLifecycle()
        var info by remember { mutableStateOf(0 to 0L) }
        var exportingPhotos by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { info = vm.testPhotosInfo() }
        TestPhotosDialog(
            enabled = enabled, count = info.first, bytes = info.second, exporting = exportingPhotos,
            onEnabled = vm::setTestPhotos,
            onExport = {
                scope.launch {
                    exportingPhotos = true
                    runCatching { vm.shareTestPhotos() }
                        .onFailure { vm.showMessage(getString(Res.string.test_photos_export_failed, it.message.orEmpty())) }
                    exportingPhotos = false
                }
            },
            onClear = { scope.launch { vm.clearTestPhotos(); info = vm.testPhotosInfo() } },
            onDismiss = { showTestPhotos = false },
        )
    }
    if (showCardPhotos) {
        val enabled by vm.cardPhotosEnabled.collectAsStateWithLifecycle()
        var info by remember { mutableStateOf(0 to 0L) }
        LaunchedEffect(Unit) { info = vm.cardPhotosInfo() }
        CardPhotosDialog(
            enabled = enabled, count = info.first, bytes = info.second,
            onEnabled = vm::setCardPhotos,
            onClear = { scope.launch { vm.clearCardPhotos(); info = vm.cardPhotosInfo() } },
            onDismiss = { showCardPhotos = false },
        )
    }
    importing?.let { preview ->
        ImportDialog(
            preview = preview,
            onImport = { replace -> vm.applyImport(preview, replace); importing = null },
            onDismiss = { importing = null },
        )
    }
    if (exporting) {
        ExportDialog(
            scope = scopeLabel,
            cards = ui.summary.cards,
            withPhotos = photoCount > 0,
            onPick = { format, photos ->
                exporting = false
                scope.launch {
                    runCatching { vm.export(format, photos) }
                        .onFailure { vm.showMessage(getString(Res.string.test_photos_export_failed, it.message.orEmpty())) }
                }
            },
            onDismiss = { exporting = false },
        )
    }
}

/** "Legal en: Modern, Legacy… · No legal en Standard (3 cartas)" para el mazo abierto. */
@Composable
private fun DeckLegality(problems: Map<String, Int>) {
    if (problems.isEmpty()) return
    val legal = problems.filterValues { it == 0 }.keys.map(Legality::displayName)
    val not = problems.filterValues { it > 0 }
    Text(
        if (legal.isEmpty()) stringResource(Res.string.deck_legal_none)
        else stringResource(Res.string.deck_legal_in, legal.joinToString(", ")),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp),
    )
    if (not.isNotEmpty() && legal.isNotEmpty()) {
        Text(
            stringResource(Res.string.deck_not_legal_in,
                not.entries.joinToString(", ") { (f, n) -> "${Legality.displayName(f)} (${n})" }),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Botón redondo de color (W U B R G y C = incoloro), como los símbolos de maná. */
@Composable
private fun ColorToggle(c: Char, selected: Boolean, onClick: () -> Unit) {
    val name = stringResource(COLOR_NAMES.getValue(c))
    val selectedName = stringResource(Res.string.color_selected, name)
    val (fill, ink) = when (c) {
        'W' -> Color(0xFFF8F1D8) to Color.Black
        'U' -> Color(0xFF2E7FD1) to Color.White
        'B' -> Color(0xFF3A3238) to Color.White
        'R' -> Color(0xFFD9443A) to Color.White
        'G' -> Color(0xFF2F8F4E) to Color.White
        else -> Color(0xFFB9B4AE) to Color.Black
    }
    Box(
        Modifier.size(36.dp)
            .clip(CircleShape)
            .background(if (selected) fill else fill.copy(alpha = 0.25f))
            .border(2.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = if (selected) selectedName else name },
        contentAlignment = Alignment.Center,
    ) {
        Text(c.toString(), color = if (selected) ink else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
    }
}

/**
 * Resultado de leer un fichero y qué hacer con él: añadirlo a la colección o
 * sustituirla (esto último pide una segunda confirmación, porque borra).
 */
@Composable
private fun ImportDialog(preview: ImportPreview, onImport: (replace: Boolean) -> Unit, onDismiss: () -> Unit) {
    val r = preview.result
    var confirmReplace by remember { mutableStateOf(false) }
    if (confirmReplace) {
        AlertDialog(
            onDismissRequest = { confirmReplace = false },
            title = { Text(stringResource(Res.string.replace_question)) },
            text = {
                val decks = if (preview.currentDecks > 0) stringResource(Res.string.replace_explain_decks, decksLabel(preview.currentDecks)) else ""
                Text(stringResource(Res.string.replace_explain, cardsLabel(preview.currentCards), decks, cardsLabel(r.cards)))
            },
            confirmButton = { TextButton(onClick = { onImport(true) }) { Text(stringResource(Res.string.replace)) } },
            dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text(stringResource(Res.string.cancel)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.import_title, preview.fileName)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (r.items.isEmpty()) {
                    Text(stringResource(Res.string.import_none))
                } else {
                    Text(stringResource(Res.string.import_recognised, cardsLabel(r.cards)), fontWeight = FontWeight.Bold)
                    if (r.decks.isNotEmpty()) Text(stringResource(Res.string.import_in_decks, decksLabel(r.decks.size), r.decks.joinToString(", ")))
                    if (r.pending > 0) Text(stringResource(Res.string.import_pending, cardsLabel(r.pending)), color = REVIEW_COLOR)
                    if (preview.targetDeck != null) {
                        Text(stringResource(Res.string.import_target_deck, preview.targetDeck.name),
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                    }
                }
                if (r.failed.isNotEmpty()) {
                    Text(pluralStringResource(Res.plurals.lines_not_recognised, r.failed.size, r.failed.size),
                        fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
                    r.failed.take(MAX_FAILED_SHOWN).forEach {
                        Text(stringResource(Res.string.import_line, it.line, it.text), style = MaterialTheme.typography.bodySmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (r.failed.size > MAX_FAILED_SHOWN) {
                        Text(stringResource(Res.string.and_n_more, r.failed.size - MAX_FAILED_SHOWN), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            Row {
                if (r.items.isNotEmpty()) {
                    if (preview.currentCards > 0) TextButton(onClick = { confirmReplace = true }) { Text(stringResource(Res.string.replace)) }
                    TextButton(onClick = { onImport(false) }) {
                        Text(stringResource(if (preview.currentCards > 0) Res.string.add else Res.string.import_action))
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

private const val MAX_FAILED_SHOWN = 20

@Composable
private fun decksLabel(n: Int) = pluralStringResource(Res.plurals.decks, n, n)

/** Elegir formato de exportación de lo que se está viendo; luego se abre el menú de compartir de Android. */
@Composable
private fun ExportDialog(
    scope: String,
    cards: Int,
    withPhotos: Boolean,
    onPick: (CollectionExport.Format, photos: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val descriptions = mapOf(
        CollectionExport.Format.CSV to Res.string.format_csv_desc,
        CollectionExport.Format.MOXFIELD to Res.string.format_moxfield_desc,
        CollectionExport.Format.TEXT to Res.string.format_text_desc,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.export_title, scope, cardsLabel(cards))) },
        text = {
            Column {
                CollectionExport.Format.entries.forEach { f ->
                    Column(Modifier.fillMaxWidth().clickable { onPick(f, false) }.padding(vertical = 10.dp)) {
                        Text(stringResource(f.label), fontWeight = FontWeight.Bold)
                        Text(stringResource(descriptions.getValue(f)), style = MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider()
                }
                if (withPhotos) {
                    Column(Modifier.fillMaxWidth().clickable { onPick(CollectionExport.Format.CSV, true) }.padding(vertical = 10.dp)) {
                        Text(stringResource(Res.string.format_csv_photos), fontWeight = FontWeight.Bold)
                        Text(stringResource(Res.string.format_csv_photos_desc), style = MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/**
 * Una carta (impresión) en la lista, con todas sus copias. Si todas son iguales, su
 * estado, idioma y foil; si no, solo la edición (el detalle está en la ficha).
 * [onEdit] y [onRemove] solo con un grupo (con varios se hace desde la ficha).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CardRowItem(
    row: CardRow, currency: Currency, deckName: String?,
    selecting: Boolean, isSelected: Boolean, onSelect: () -> Unit,
    onClick: () -> Unit, onEdit: (() -> Unit)?, onMove: () -> Unit, onRemove: (() -> Unit)?,
) {
    val g = row.first
    var menu by remember { mutableStateOf(false) }
    // Pulsación larga: selecciona. Seleccionando, tocar marca o desmarca.
    Row(
        Modifier.fillMaxWidth()
            .background(if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = if (selecting) onSelect else onClick, onLongClick = onSelect)
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CardThumb(g.smallImageUrl, 44.dp)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (row.needsReview) {
                    Icon(Icons.Default.Warning, stringResource(Res.string.pending_review), tint = REVIEW_COLOR, modifier = Modifier.size(16.dp))
                }
                Text(g.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val details = if (row.groups.size == 1) " · ${g.condition} · ${g.lang.uppercase()}${if (g.foil) " · Foil" else ""}" else ""
            Text("${g.setCode.uppercase()} #${g.collectorNumber}$details", style = MaterialTheme.typography.bodySmall)
            deckName?.let {
                Text(stringResource(Res.string.deck_named, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val trading = row.groups.filter { it.forTrade }.sumOf { it.quantity }
            if (trading > 0) {
                Text(if (trading == row.quantity) stringResource(Res.string.for_trade) else stringResource(Res.string.n_for_trade, trading),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("x${row.quantity}", style = MaterialTheme.typography.bodySmall)
            Text(formatPrice(row.value, currency), fontWeight = FontWeight.Bold)
        }
        if (selecting) {
            Checkbox(checked = isSelected, onCheckedChange = { onSelect() })
        } else Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(Res.string.more_options)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(Res.string.select_several)) }, onClick = { menu = false; onSelect() })
                DropdownMenuItem(text = { Text(stringResource(Res.string.move_to_deck)) }, onClick = { menu = false; onMove() })
                onEdit?.let { DropdownMenuItem(text = { Text(stringResource(Res.string.change_edition)) }, onClick = { menu = false; it() }) }
                onRemove?.let { DropdownMenuItem(text = { Text(stringResource(Res.string.remove_one)) }, onClick = { menu = false; it() }) }
            }
        }
    }
}

/** Qué copias de un grupo se cambian: las [count] más recientes, o las de [chosen] (por su foto). */
private data class CopiesPick(val group: CollectionGroup, val count: Int, val chosen: Set<Long> = emptySet())

/**
 * Editar las copias de un grupo de la ficha: cuántas (todas por defecto) o cuáles (tocando
 * sus fotos), y qué se les cambia (estado, idioma, foil, mazo). Las cambiadas pasan a su
 * propio grupo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CopiesDialog(
    group: CollectionGroup,
    decks: List<CollectionStore.Deck>,
    /** La edición existe en normal y en foil (si no, el acabado no se elige: va con la edición). */
    foilChoice: Boolean,
    /** Moneda del precio de compra que se apunta. */
    currency: Currency,
    loadPhotos: suspend () -> List<CopyPhoto>,
    /** Copia elegida de entrada (se tocó su foto en la ficha). */
    initialChosen: Long?,
    onApply: (CopiesPick, CollectionStore.CopyChange) -> Unit,
    onEdition: (CopiesPick) -> Unit,
    onRemove: (CopiesPick) -> Unit,
    onDismiss: () -> Unit,
) {
    var photos by remember { mutableStateOf<List<CopyPhoto>>(emptyList()) }
    LaunchedEffect(group) { photos = loadPhotos() }
    var chosen by remember { mutableStateOf(setOfNotNull(initialChosen?.takeIf { group.quantity > 1 })) }
    var countValue by remember { mutableStateOf(group.quantity) }
    var countText by remember { mutableStateOf(group.quantity.toString()) }
    fun setCount(n: Int) { countValue = n.coerceIn(1, group.quantity); countText = countValue.toString() }
    // Con fotos elegidas, son esas copias; si no, las [countValue] más recientes.
    val count = if (chosen.isEmpty()) countValue else chosen.size
    val pick = CopiesPick(group, count, chosen)
    var condition by remember { mutableStateOf(group.condition) }
    var lang by remember { mutableStateOf(group.lang) }
    var foil by remember { mutableStateOf(group.foil) }
    var deckId by remember { mutableStateOf(group.deckId) }
    var forTrade by remember { mutableStateOf(group.forTrade) }
    // Precio de compra por copia: el que tengan (la media si varían) o vacío.
    val initialPaid = group.paidUnit?.let { moneyText(it) }.orEmpty()
    var paidText by remember { mutableStateOf(initialPaid) }
    val paidValue = paidText.replace(',', '.').toDoubleOrNull()
    val paidChanged = paidText.trim() != initialPaid && (paidText.isBlank() || paidValue != null)
    var confirmRemove by remember { mutableStateOf(false) }
    val change = CollectionStore.CopyChange(
        condition = condition.takeIf { it != group.condition },
        lang = lang.takeIf { it != group.lang },
        foil = foil.takeIf { it != group.foil },
        deckId = deckId, moveDeck = deckId != group.deckId,
        forTrade = forTrade.takeIf { it != group.forTrade },
        setPaid = paidChanged, paid = paidValue?.takeIf { paidText.isNotBlank() }, paidCurrency = currency.name,
    )
    val changed = change.condition != null || change.lang != null || change.foil != null || change.moveDeck ||
        change.forTrade != null || change.setPaid

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(Res.string.delete_question, cardsLabel(count))) },
            confirmButton = {
                Button(onClick = { onRemove(pick) }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                    Text(stringResource(Res.string.delete))
                }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(Res.string.cancel)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(group.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                // Las fotos de las copias; con varias, se eligen cuáles cambiar tocándolas.
                val canPick = group.quantity > 1
                if (photos.isNotEmpty()) {
                    if (canPick) Text(stringResource(Res.string.pick_by_photo), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        photos.forEach { ph ->
                            val on = ph.entryId in chosen
                            Box(Modifier.clip(RoundedCornerShape(6.dp))
                                .border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
                                .clickable(enabled = canPick) { chosen = if (on) chosen - ph.entryId else chosen + ph.entryId }) {
                                AsyncImage(model = ph.path.toPath(), contentDescription = stringResource(Res.string.your_photo),
                                    contentScale = ContentScale.Fit, modifier = Modifier.height(120.dp))
                                if (on) Icon(Icons.Default.Check, null, Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp)
                                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(11.dp)),
                                    tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                if (chosen.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.n_of_m, count, group.quantity), Modifier.weight(1f))
                        OutlinedButton(onClick = { chosen = emptySet() }) { Text(stringResource(Res.string.pick_by_number)) }
                    }
                } else if (group.quantity > 1) {
                    // Cuántas: con − y +, o escribiendo el número.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.copies), Modifier.weight(1f))
                        FilledTonalIconButton(onClick = { setCount(count - 1) }, enabled = count > 1) { Text("−", style = MaterialTheme.typography.titleLarge) }
                        TextInput(
                            value = countText,
                            onValueChange = { t ->
                                countText = t.filter(Char::isDigit).take(5)
                                countText.toIntOrNull()?.let { countValue = it.coerceIn(1, group.quantity) }
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(72.dp),
                        )
                        FilledTonalIconButton(onClick = { setCount(count + 1) }, enabled = count < group.quantity) { Text("+", style = MaterialTheme.typography.titleLarge) }
                    }
                    Text(stringResource(Res.string.n_of_m, count, group.quantity), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.End))
                }

                Text(stringResource(Res.string.condition_label), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CONDITIONS.forEach { c -> FilterChip(selected = condition == c, onClick = { condition = c }, label = { Text(c) }) }
                }
                Text(stringResource(Res.string.language), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                LanguageChips(lang, onChange = { lang = it }, spacing = 6.dp)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (foilChoice) FilterChip(selected = foil, onClick = { foil = !foil }, label = { Text(stringResource(Res.string.foil)) })
                    FilterChip(selected = forTrade, onClick = { forTrade = !forTrade },
                        leadingIcon = { Icon(AppIcons.SwapHoriz, null, Modifier.size(18.dp)) },
                        label = { Text(stringResource(Res.string.for_trade)) })
                    if (decks.isNotEmpty()) Box {
                        var open by remember { mutableStateOf(false) }
                        val name = decks.firstOrNull { it.id == deckId }?.name ?: stringResource(Res.string.no_deck)
                        FilterChip(selected = deckId != null, onClick = { open = true },
                            label = { Text(stringResource(Res.string.deck_named, name), maxLines = 1, overflow = TextOverflow.Ellipsis) })
                        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                            DropdownMenuItem(text = { Text(stringResource(Res.string.no_deck)) }, onClick = { open = false; deckId = null })
                            decks.forEach { d ->
                                DropdownMenuItem(text = { Text(d.name) }, onClick = { open = false; deckId = d.id })
                            }
                        }
                    }
                }
                // Lo que se pagó por cada copia: para ver la ganancia en Valor.
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.paid_per_card), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    TextInput(
                        value = paidText,
                        onValueChange = { t -> paidText = t.filter { it.isDigit() || it == '.' || it == ',' }.take(9) },
                        singleLine = true,
                        placeholder = { Text("0,00") },
                        trailingIcon = { Text(currency.symbol) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.width(120.dp),
                    )
                }
                FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onEdition(pick) }) {
                        Icon(Icons.Default.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp))
                        Text(stringResource(Res.string.change_edition))
                    }
                    OutlinedButton(onClick = { confirmRemove = true }, border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)) {
                        Icon(Icons.Default.Delete, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error); Spacer(Modifier.size(6.dp))
                        Text(stringResource(Res.string.remove_n, cardsLabel(count)), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onApply(pick, change) }, enabled = changed) { Text(stringResource(Res.string.apply)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** Mover varias filas enteras a un mazo (o sacarlas del suyo). [onMove]: mazo, o nombre de uno nuevo. */
@Composable
private fun MoveManyDialog(
    count: Int,
    decks: List<CollectionStore.Deck>,
    anyInDeck: Boolean,
    onMove: (deckId: Long?, newName: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.move_many_title, cardsLabel(count))) },
        text = {
            Column {
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    if (anyInDeck) {
                        item {
                            Text(stringResource(Res.string.take_out_of_deck), Modifier.fillMaxWidth().clickable { onMove(null, null) }
                                .padding(vertical = 12.dp))
                            HorizontalDivider()
                        }
                    }
                    items(decks, key = { it.id }) { d ->
                        Text(stringResource(Res.string.deck_with_count, d.name, d.cards), Modifier.fillMaxWidth().clickable { onMove(d.id, null) }
                            .padding(vertical = 12.dp))
                        HorizontalDivider()
                    }
                }
                TextInput(
                    value = newName, onValueChange = { newName = it }, singleLine = true,
                    label = { Text(stringResource(Res.string.or_to_new_deck)) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onMove(null, newName) }, enabled = newName.isNotBlank()) { Text(stringResource(Res.string.create_and_move)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** Mover copias de una fila a un mazo (o sacarlas de su mazo). */
@Composable
private fun MoveToDeckDialog(
    group: CollectionGroup,
    decks: List<CollectionStore.Deck>,
    onMove: (deckId: Long?, count: Int) -> Unit,
    onCreateAndMove: (name: String, count: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var count by remember { mutableStateOf(group.quantity) }
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.move_title, group.name)) },
        text = {
            Column {
                if (group.quantity > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.copies), Modifier.weight(1f))
                        TextButton(onClick = { if (count > 1) count-- }) { Text("−") }
                        Text(stringResource(Res.string.n_of_m, count, group.quantity), fontWeight = FontWeight.Bold)
                        TextButton(onClick = { if (count < group.quantity) count++ }) { Text("+") }
                    }
                }
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    if (group.deckId != null) {
                        item {
                            Text(stringResource(Res.string.take_out_of_deck), Modifier.fillMaxWidth().clickable { onMove(null, count) }
                                .padding(vertical = 12.dp))
                            HorizontalDivider()
                        }
                    }
                    items(decks.filter { it.id != group.deckId }, key = { it.id }) { d ->
                        Text(stringResource(Res.string.deck_with_count, d.name, d.cards), Modifier.fillMaxWidth().clickable { onMove(d.id, count) }
                            .padding(vertical = 12.dp))
                        HorizontalDivider()
                    }
                }
                TextInput(
                    value = newName, onValueChange = { newName = it }, singleLine = true,
                    label = { Text(stringResource(Res.string.or_to_new_deck)) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreateAndMove(newName, count) }, enabled = newName.isNotBlank()) { Text(stringResource(Res.string.create_and_move)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun DeckNameDialog(title: String, initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            TextInput(value = name, onValueChange = { name = it }, singleLine = true,
                label = { Text(stringResource(Res.string.deck_name)) }, modifier = Modifier.fillMaxWidth())
        },
        confirmButton = { TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text(stringResource(Res.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/**
 * Selector de edición a pantalla completa. Arriba, la edición actual (sugerida)
 * con un botón para darla por buena; debajo, un buscador y la lista, ordenada por
 * parecido con la ilustración fotografiada si se conoce.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PrintingPicker(
    title: String,
    subtitle: String?,
    load: suspend () -> List<PrintingOption>,
    currentId: String?,
    currency: Currency,
    foil: Boolean,
    lang: String,
    onLangChange: (String) -> Unit,
    onConfirm: (() -> Unit)?,
    onPick: (CardPrinting) -> Unit,
    onDismiss: () -> Unit,
    /** Fotos de las copias que se revisan o cambian (rutas o JPEG), para saber cuáles son. */
    photos: suspend () -> List<Any> = { emptyList() },
    /** Sin elegir idioma (la lista de deseos no lo guarda). */
    chooseLanguage: Boolean = true,
) {
    var options by remember(title, currentId) { mutableStateOf<List<PrintingOption>?>(null) }
    var query by remember(title, currentId) { mutableStateOf("") }
    var shots by remember(title, currentId) { mutableStateOf<List<Any>>(emptyList()) }
    LaunchedEffect(title, currentId) { options = load() }
    LaunchedEffect(title, currentId) { shots = runCatching { photos() }.getOrDefault(emptyList()) }

    // Dentro del diálogo no llegan los márgenes de las barras del sistema: se miden fuera. El
    // diálogo empieza bajo la barra de estado pero mide toda la pantalla: sobra también ese alto.
    val bottomBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(bottom = bottomBar).imePadding().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = REVIEW_COLOR) }
                    }
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(Res.string.close)) }
                }

                // Todo lo de encima de las ediciones se va con ellas al desplazar: si no, en un
                // móvil con la foto y el teclado apenas quedaba sitio para una fila.
                val list = options
                val current = list?.firstOrNull { it.printing.id == currentId }?.printing
                val filtered = list?.filter { matchesPrinting(it.printing, query) }.orEmpty()
                // Al llegar la lista, la foto y la edición sugerida se insertan encima de la
                // primera fila visible y la lista se quedaba desplazada: se vuelve arriba.
                val pickerState = rememberLazyListState()
                LaunchedEffect(list != null, shots.isNotEmpty()) { pickerState.scrollToItem(0) }
                LazyColumn(Modifier.fillMaxSize(), state = pickerState) {
                    if (shots.isNotEmpty()) item(key = "photos") {
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            shots.forEach { model ->
                                AsyncImage(model = model, contentDescription = stringResource(Res.string.your_photo),
                                    contentScale = ContentScale.Fit, modifier = Modifier.height(140.dp).clip(RoundedCornerShape(8.dp)))
                            }
                        }
                    }
                    if (current != null) item(key = "current") {
                        Surface(tonalElevation = 3.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.padding(vertical = 8.dp)) {
                            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                CardThumb(current.smallImageUrl, 64.dp)
                                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                    Text(stringResource(if (onConfirm != null) Res.string.suggested_edition else Res.string.current_edition),
                                        style = MaterialTheme.typography.labelMedium)
                                    Text(current.setName, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text("${current.setCode.uppercase()} #${current.collectorNumber} · ${current.releasedAt?.take(4) ?: ""} · " +
                                        formatPrice(current.prices.of(currency, foil), currency), style = MaterialTheme.typography.bodySmall)
                                }
                                if (onConfirm != null) {
                                    Button(onClick = onConfirm) {
                                        Icon(Icons.Default.Check, null, Modifier.size(18.dp))
                                        Spacer(Modifier.size(4.dp))
                                        Text(stringResource(Res.string.is_correct))
                                    }
                                }
                            }
                        }
                    }
                    item(key = "search") {
                        Column(Modifier.padding(top = 8.dp)) {
                            // El idioma en un solo botón desplegable: los chips ocupaban dos filas.
                            if (chooseLanguage) LanguageDropdown(lang, onLangChange)
                            TextInput(
                                value = query, onValueChange = { query = it }, singleLine = true,
                                placeholder = { Text(stringResource(Res.string.search_edition), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = { Icon(Icons.Default.Search, null) },
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            )
                            if (list != null) {
                                val byPhoto = list.any { it.similarity != null }
                                Text(
                                    stringResource(Res.string.editions_count, filtered.size, list.size) + " · " +
                                        stringResource(if (byPhoto) Res.string.sorted_by_photo else Res.string.sorted_by_date),
                                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp),
                                )
                                // Quien no conoce las ediciones no sabe cuál es la suya: dónde mirarlo.
                                Text(stringResource(Res.string.edition_hint), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
                            }
                        }
                    }
                    if (list == null) {
                        item(key = "loading") {
                            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        }
                    } else {
                        items(filtered, key = { it.printing.id }) { opt ->
                            PrintingRow(opt, opt.printing.id == currentId, currency, foil, onClick = { onPick(opt.printing) })
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

/** "Idioma: Español ▾": el idioma de la carta en un solo botón, con todos en el desplegable. */
@Composable
private fun LanguageDropdown(lang: String, onChange: (String) -> Unit) {
    Box {
        var open by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { open = true }) {
            Icon(AppIcons.Translate, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp))
            Text(stringResource(Res.string.language_value, languageName(lang)))
            Icon(Icons.Default.ArrowDropDown, null, Modifier.size(20.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (LANGUAGES + MORE_LANGUAGES).forEach { code ->
                DropdownMenuItem(
                    text = { Text(languageName(code), fontWeight = if (code == lang) FontWeight.Bold else null) },
                    leadingIcon = { if (code == lang) Icon(Icons.Default.Check, null, Modifier.size(18.dp)) },
                    onClick = { open = false; onChange(code) },
                )
            }
        }
    }
}

@Composable
private fun PrintingRow(opt: PrintingOption, isCurrent: Boolean, currency: Currency, foil: Boolean, onClick: () -> Unit) {
    val p = opt.printing
    Row(
        Modifier.fillMaxWidth()
            .background(if (isCurrent) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CardThumb(p.smallImageUrl, 56.dp)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(p.setName, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${p.setCode.uppercase()} #${p.collectorNumber} · ${p.releasedAt?.take(4) ?: ""}",
                style = MaterialTheme.typography.bodySmall)
            opt.similarity?.let {
                Text(stringResource(Res.string.similarity, (it.coerceAtLeast(0.0) * 100).toInt()),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (it >= 0.6) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(formatPrice(p.prices.of(currency, foil), currency))
    }
}

/** El texto de búsqueda casa con nombre de la edición, código, número o año (sin tildes ni mayúsculas). */
private fun matchesPrinting(p: CardPrinting, query: String): Boolean {
    val q = fold(query.trim())
    if (q.isEmpty()) return true
    return q.split(Regex("\\s+")).all { word ->
        fold(p.setName).contains(word) || p.setCode.startsWith(word) ||
            p.collectorNumber.lowercase().startsWith(word) || (p.releasedAt?.startsWith(word) == true)
    }
}

private fun fold(s: String) = nfkd(s)
    .filter { it.code !in 0x300..0x36F }
    .lowercase()

/** Añadir una carta buscándola por nombre (para las que el escáner no lee). */
@Composable
private fun ManualAddDialog(vm: CollectionViewModel, currency: Currency, onDismiss: () -> Unit) {
    AddCardDialog(
        search = vm::searchNames, options = { vm.optionsFor(it, null) }, languageOf = vm::languageOfName,
        currency = currency, onAdd = { p, lang -> vm.addManual(p, foil = false, lang = lang) }, onDismiss = onDismiss,
    )
}

/**
 * Buscar una carta por su nombre (en inglés o traducido) y elegir la edición; al elegirla se
 * añade ([onAdd]), se dice cuál y se puede seguir con otra. Si el nombre escrito es una
 * traducción ("Contrahechizo"), ese idioma sale ya elegido.
 */
@Composable
internal fun AddCardDialog(
    search: suspend (String) -> List<String>,
    options: suspend (String) -> List<PrintingOption>,
    languageOf: suspend (String) -> String?,
    currency: Currency,
    onAdd: (CardPrinting, lang: String) -> Unit,
    onDismiss: () -> Unit,
    title: String = stringResource(Res.string.add_card),
    chooseLanguage: Boolean = true,
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<String>()) }
    var chosen by remember { mutableStateOf<String?>(null) }
    var lang by remember { mutableStateOf("en") }
    var added by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query) {
        delay(150)
        results = if (query.length >= 2) search(query) else emptyList()
    }

    val name = chosen
    if (name != null) {
        PrintingPicker(
            title = name, subtitle = stringResource(Res.string.choose_edition_to_add),
            load = { options(name) }, currentId = null, currency = currency, foil = false,
            lang = lang, onLangChange = { lang = it }, onConfirm = null,
            onPick = { p ->
                onAdd(p, lang)
                added = "${p.name} (${p.setCode.uppercase()} #${p.collectorNumber})"
                chosen = null
            },
            onDismiss = { chosen = null },
            chooseLanguage = chooseLanguage,
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                TextInput(value = query, onValueChange = { query = it; added = null }, singleLine = true,
                    label = { Text(stringResource(Res.string.card_name_hint)) }, modifier = Modifier.fillMaxWidth())
                added?.let {
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(Res.string.added_card, it), Modifier.padding(start = 6.dp),
                            color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(results) { n ->
                        Text(n, Modifier.fillMaxWidth().clickable {
                            scope.launch {
                                lang = languageOf(query) ?: "en"
                                chosen = n
                            }
                        }.padding(vertical = 10.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}

/** La colección vacía: tres pasos para empezar, y escanear o importar. */
@Composable
private fun WelcomeGuide(onScan: () -> Unit, onImport: () -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
        Text(stringResource(Res.string.welcome_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        listOf(Res.string.welcome_step1, Res.string.welcome_step2, Res.string.welcome_step3).forEachIndexed { i, step ->
            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.Top) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(28.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("${i + 1}", color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
                    }
                }
                Text(stringResource(step), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
            }
        }
        Button(onClick = onScan, modifier = Modifier.fillMaxWidth().padding(top = 24.dp)) {
            Icon(Icons.Default.Search, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp))
            Text(stringResource(Res.string.start_scanning))
        }
        OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Icon(AppIcons.Upload, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp))
            Text(stringResource(Res.string.import_cards).removeSuffix("…"))
        }
    }
}

/** "12.5" -> "12,50" para el campo del precio de compra. */
internal fun moneyText(v: Double): String = v.fixed(2).replace('.', ',')
