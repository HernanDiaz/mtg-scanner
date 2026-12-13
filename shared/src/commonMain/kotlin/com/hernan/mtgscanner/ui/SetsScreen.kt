package com.hernan.mtgscanner.ui

import org.jetbrains.compose.resources.pluralStringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hernan.mtgscanner.data.Currency
import com.hernan.mtgscanner.data.SetCompletion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Barra de progreso de una edición: "180 / 291 · 61 %". */
@Composable
internal fun SetProgressRow(p: SetCompletion.Progress, onClick: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 8.dp)) {
        // Sin acción es la cabecera de la propia edición: el nombre ya está en el título.
        if (onClick != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
            if (p.complete) Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp))
        }
        Text(
            stringResource(Res.string.set_progress, p.owned, p.total, if (p.owned > 0 && p.percent == 0) "<1" else p.percent.toString()) +
                " · " + p.code.uppercase() + (p.releasedAt?.take(4)?.let { " · $it" } ?: "") +
                (if (p.extras > 0) " · " + stringResource(Res.string.set_extras, p.extras) else ""),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LinearProgressIndicator(
            progress = { if (p.total == 0) 0f else p.owned.toFloat() / p.total },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
    }
}

/**
 * Completar ediciones: las ediciones de las que tienes cartas (o cualquiera, buscándola)
 * y, al tocar una, sus cartas con las que te faltan.
 */
@Composable
fun SetsDialog(vm: CollectionViewModel, currency: Currency, onDismiss: () -> Unit, initialSet: SetCompletion.Progress? = null) {
    var open by remember { mutableStateOf(initialSet) }
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(bottom = bottom)) {
                val set = open
                if (set == null) SetList(vm, onOpen = { open = it }, onClose = onDismiss)
                else SetDetail(vm, set, currency, onBack = { if (initialSet != null) onDismiss() else open = null })
            }
        }
    }
    PlatformBackHandler(enabled = open != null && initialSet == null) { open = null }
}

@Composable
private fun ColumnScope.SetList(vm: CollectionViewModel, onOpen: (SetCompletion.Progress) -> Unit, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var mine by remember { mutableStateOf<List<SetCompletion.Progress>?>(null) }
    var found by remember { mutableStateOf<List<SetCompletion.Progress>>(emptyList()) }
    LaunchedEffect(Unit) { mine = vm.setProgress() }
    LaunchedEffect(query) {
        if (query.trim().length < 2) { found = emptyList(); return@LaunchedEffect }
        delay(250)
        found = vm.searchSets(query)
    }
    Header(stringResource(Res.string.sets_title), onBack = onClose)
    OutlinedTextField(
        value = query, onValueChange = { query = it }, singleLine = true,
        leadingIcon = { Icon(Icons.Default.Search, null) },
        placeholder = { Text(stringResource(Res.string.sets_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    )
    val list = mine
    when {
        list == null -> CircularProgressIndicator(Modifier.padding(24.dp).align(Alignment.CenterHorizontally))
        else -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            val shown = if (query.trim().length >= 2) found else list
            if (query.trim().length < 2) {
                item {
                    Text(stringResource(if (list.isEmpty()) Res.string.sets_none else Res.string.sets_hint),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp))
                }
            }
            items(shown, key = { it.code }) { p ->
                SetProgressRow(p, onClick = { onOpen(p) })
                HorizontalDivider()
            }
        }
    }
}

private enum class SetFilter { ALL, MISSING, OWNED }

@Composable
private fun ColumnScope.SetDetail(vm: CollectionViewModel, set: SetCompletion.Progress, currency: Currency, onBack: () -> Unit) {
    var cards by remember { mutableStateOf<List<SetCompletion.Card>?>(null) }
    var filter by remember { mutableStateOf(SetFilter.MISSING) }
    var confirmWish by remember { mutableStateOf(false) }
    var added by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(set.code) { cards = vm.setCards(set.code) }
    var wished by remember { mutableStateOf(emptySet<String>()) }
    Header(set.name, onBack = onBack)
    val all = cards
    if (all == null) {
        CircularProgressIndicator(Modifier.padding(24.dp).align(Alignment.CenterHorizontally))
        return
    }
    val missing = all.filter { it.main && it.copies == 0 }
    val missingCost = missing.mapNotNull { it.printing.prices.of(currency, foil = false) }.sum()
    Column(Modifier.padding(horizontal = 16.dp)) {
        SetProgressRow(set.copy(owned = all.count { it.main && it.copies > 0 }), onClick = null)
        if (missing.isNotEmpty()) {
            Text(pluralStringResource(Res.plurals.set_missing_cost, missing.size, missing.size, formatPrice(missingCost, currency)),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
        }
        Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SetFilter.entries.forEach { f ->
                FilterChip(selected = filter == f, onClick = { filter = f }, label = {
                    Text(stringResource(when (f) {
                        SetFilter.ALL -> Res.string.set_filter_all
                        SetFilter.MISSING -> Res.string.set_filter_missing
                        SetFilter.OWNED -> Res.string.set_filter_owned
                    }))
                })
            }
        }
    }
    val shown = when (filter) {
        SetFilter.ALL -> all
        SetFilter.MISSING -> all.filter { it.copies == 0 }
        SetFilter.OWNED -> all.filter { it.copies > 0 }
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
        items(shown, key = { it.printing.id }) { c ->
            SetCardRow(c, currency, wished = c.printing.id in wished, onWish = {
                vm.addToWishlist(listOf(c.printing)); wished = wished + c.printing.id
            })
        }
    }
    if (missing.isNotEmpty()) {
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { confirmWish = true }, enabled = !added) {
                Icon(if (added) Icons.Default.Check else Icons.Default.FavoriteBorder, null, Modifier.size(18.dp))
                Text(stringResource(if (added) Res.string.added_missing else Res.string.add_missing_to_wishlist),
                    modifier = Modifier.padding(start = 6.dp))
            }
            val title = stringResource(Res.string.set_missing_share, set.name)
            OutlinedButton(onClick = {
                vm.shareText(missing.joinToString("\n") { "1 ${it.printing.name} (${set.code.uppercase()}) ${it.printing.collectorNumber}" }, title)
            }) {
                Icon(Icons.Default.Share, null, Modifier.size(18.dp))
                Text(stringResource(Res.string.share_list), modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
    if (confirmWish) {
        AlertDialog(
            onDismissRequest = { confirmWish = false },
            title = { Text(stringResource(Res.string.add_missing_to_wishlist)) },
            text = { Text(pluralStringResource(Res.plurals.set_wish_confirm, missing.size, missing.size, set.name)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmWish = false; added = true
                    scope.launch { vm.addToWishlist(missing.map { it.printing }) }
                }) { Text(stringResource(Res.string.add)) }
            },
            dismissButton = { TextButton(onClick = { confirmWish = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

@Composable
private fun SetCardRow(c: SetCompletion.Card, currency: Currency, wished: Boolean, onWish: () -> Unit) {
    val have = c.copies > 0
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("#" + c.printing.collectorNumber, Modifier.width(48.dp), style = MaterialTheme.typography.bodySmall, color = dim)
        Column(Modifier.weight(1f)) {
            Text(c.printing.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (have) FontWeight.Bold else null, color = if (have) MaterialTheme.colorScheme.onSurface else dim)
            Text(c.printing.rarity?.let { rarityLabel(it) }.orEmpty() + if (!c.main) " · " + stringResource(Res.string.set_extra_card) else "",
                style = MaterialTheme.typography.bodySmall, color = dim)
        }
        Text(formatPrice(c.printing.prices.of(currency, foil = false), currency), style = MaterialTheme.typography.bodySmall,
            color = dim, modifier = Modifier.padding(horizontal = 8.dp))
        if (have) Text("×${c.copies}", Modifier.width(40.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        else IconButton(onClick = onWish, enabled = !wished, modifier = Modifier.size(40.dp)) {
            Icon(if (wished) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                if (wished) stringResource(Res.string.added_to_wishlist, c.printing.name) else stringResource(Res.string.add_to_wishlist), Modifier.size(20.dp),
                tint = if (wished) MaterialTheme.colorScheme.primary else dim)
        }
    }
}

@Composable
private fun Header(title: String, onBack: () -> Unit) {
    Row(Modifier.padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.close)) }
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
