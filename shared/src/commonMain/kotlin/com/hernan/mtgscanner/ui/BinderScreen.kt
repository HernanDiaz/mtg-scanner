package com.hernan.mtgscanner.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Páginas de carpeta (en pruebas): foto de una página, rejilla con lo reconocido, valor, qué
 * buscas y qué tienes; añadir todo a la colección o marcar lo que te interesa para un cambio.
 */
@Composable
fun BinderScreen(vm: BinderViewModel = LocalServices.current.let { s -> viewModel { BinderViewModel(s) } }) {
    val ui by vm.ui.collectAsState()
    val source = rememberPagePhotoSource(vm::onPhoto)
    var editing by remember { mutableStateOf<PageSlot?>(null) }
    var offering by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        Text(stringResource(Res.string.binder_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp))
        val progress = ui.progress
        when {
            progress != null -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                CircularProgressIndicator()
                Spacer(Modifier.height(16.dp))
                Text(
                    if (progress.second == 0) stringResource(Res.string.binder_reading)
                    else stringResource(Res.string.binder_reading_cards, progress.first + 1, progress.second)
                )
            }
            ui.slots.isEmpty() || ui.nothingFound -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(Res.string.binder_intro))
                if (ui.nothingFound) Text(stringResource(Res.string.binder_nothing), color = MaterialTheme.colorScheme.error)
                Button(onClick = source.takePhoto, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.binder_take_photo)) }
                OutlinedButton(onClick = source.pickPhoto, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.binder_pick_photo)) }
            }
            else -> Column(Modifier.fillMaxSize()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Text(stringResource(Res.string.binder_page_value, formatPrice(ui.total, ui.currency)),
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(stringResource(Res.string.binder_hint), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(ui.slots, key = { it.index }) { slot ->
                        SlotTile(slot, ui, onClick = { if (slot.printing != null) vm.toggleSelected(slot) }, onReview = { editing = slot })
                    }
                }
                BottomActions(ui, vm,
                    onOffer = { offering = true },
                    onAdded = { n -> scope.launch { message = cardsText(n) } },
                    onNewPage = vm::newPage,
                )
            }
        }
    }

    editing?.let { slot ->
        val p = slot.printing ?: return@let
        PrintingPicker(
            title = p.name, subtitle = null,
            load = { vm.editionOptions(slot) }, photos = { listOf(slot.photo) },
            currentId = p.id, currency = ui.currency, foil = false, lang = slot.lang,
            onLangChange = { vm.setLanguage(slot, it); editing = slot.copy(lang = it) },
            onConfirm = if (!slot.exact) { { vm.confirm(slot); editing = null } } else null,
            onPick = { vm.changeEdition(slot, it); editing = null },
            onDismiss = { editing = null },
        )
    }
    if (offering) OfferDialog(ui, onDismiss = { offering = false })
    message?.let { m ->
        AlertDialog(
            onDismissRequest = { message = null },
            text = { Text(stringResource(Res.string.binder_added, m)) },
            confirmButton = { TextButton(onClick = { message = null }) { Text(stringResource(Res.string.close)) } },
        )
    }
}

@Composable
private fun SlotTile(slot: PageSlot, ui: BinderUi, onClick: () -> Unit, onReview: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val selectedColor = MaterialTheme.colorScheme.primary
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = if (slot.selected) BorderStroke(3.dp, selectedColor) else null,
        modifier = Modifier.fillMaxWidth().clip(shape).clickable(onClick = onClick),
    ) {
        Column {
            Box {
                AsyncImage(
                    model = slot.photo, contentDescription = slot.name, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(63f / 88f),
                )
                if (slot.selected) Icon(Icons.Default.CheckCircle, null, tint = selectedColor,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).background(Color.White, CircleShape))
                if (slot.printing != null && !slot.exact) {
                    Box(
                        Modifier.align(Alignment.TopStart).padding(4.dp).size(28.dp)
                            .background(MaterialTheme.colorScheme.tertiary, CircleShape).clickable(onClick = onReview),
                        contentAlignment = Alignment.Center,
                    ) { Text("?", color = MaterialTheme.colorScheme.onTertiary, fontWeight = FontWeight.Bold) }
                }
            }
            Column(Modifier.padding(6.dp)) {
                val p = slot.printing
                if (p == null) {
                    Text(stringResource(Res.string.binder_unread), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                } else {
                    Text(p.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${p.setCode.uppercase()} ${p.collectorNumber}", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        modifier = Modifier.clickable(onClick = onReview))
                    Text(formatPrice(ui.price(slot), ui.currency), style = MaterialTheme.typography.bodySmall)
                    if (p.name in ui.wished) Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Favorite, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(12.dp))
                        Text(" " + stringResource(Res.string.binder_wanted), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                    val owned = ui.owned[p.name] ?: 0
                    if (owned > 0) Text(stringResource(Res.string.binder_owned, owned), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun BottomActions(ui: BinderUi, vm: BinderViewModel, onOffer: () -> Unit, onAdded: (Int) -> Unit, onNewPage: () -> Unit) {
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val selected = ui.selected
            if (selected.isNotEmpty()) {
                Text(stringResource(Res.string.binder_selected, cardsLabel(selected.size), formatPrice(ui.selectedTotal, ui.currency)),
                    fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onOffer, modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.binder_offer)) }
                    OutlinedButton(onClick = vm::clearSelection, modifier = Modifier.weight(1f)) {
                        Text(stringResource(Res.string.binder_clear_selection), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.addAll(onAdded) }, enabled = ui.toAdd > 0, modifier = Modifier.weight(1f)) {
                        Text(stringResource(Res.string.binder_add_all, ui.toAdd), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(onClick = onNewPage) { Text(stringResource(Res.string.binder_new_page)) }
                }
            }
        }
    }
}

/** Qué ofrecer a cambio de las cartas marcadas, de entre tus cartas para cambio. */
@Composable
private fun OfferDialog(ui: BinderUi, onDismiss: () -> Unit) {
    val target = ui.selectedTotal
    val offer = remember(ui.tradeCards, target) { suggestTrade(ui.tradeCards, target) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.binder_offer_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (offer.isEmpty()) {
                    Text(stringResource(Res.string.binder_offer_none))
                } else {
                    val sum = offer.sumOf { (g, n) -> (g.unitPrice ?: 0.0) * n }
                    Text(stringResource(Res.string.binder_offer_text, formatPrice(target, ui.currency), formatPrice(sum, ui.currency)))
                    for ((g, n) in offer) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text((if (n > 1) "$n× " else "") + g.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(8.dp))
                        Text(formatPrice((g.unitPrice ?: 0.0) * n, ui.currency), textAlign = TextAlign.End)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}
