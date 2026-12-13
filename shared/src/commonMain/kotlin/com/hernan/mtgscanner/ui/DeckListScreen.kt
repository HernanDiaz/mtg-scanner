package com.hernan.mtgscanner.ui

import org.jetbrains.compose.resources.pluralStringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hernan.mtgscanner.data.CollectionStore
import com.hernan.mtgscanner.data.Currency
import com.hernan.mtgscanner.data.DeckCheck
import com.hernan.mtgscanner.data.DeckList
import com.hernan.mtgscanner.data.Legality
import com.hernan.mtgscanner.data.fixed
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * La lista de un mazo: las cartas que debe llevar (se tengan o no), con la curva de maná,
 * los tipos, la legalidad y lo que falta (y cuánto cuesta).
 */
@Composable
fun DeckListDialog(vm: CollectionViewModel, deck: CollectionStore.Deck, currency: Currency, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var lines by remember { mutableStateOf<List<DeckList.Line>?>(null) }
    var pasting by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var addedMissing by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var confirmReplace by remember { mutableStateOf(false) }
    LaunchedEffect(reload) { lines = vm.deckLines(deck.id) }
    fun change(e: DeckList.Entry) = scope.launch { vm.setDeckListLine(deck.id, e); reload++ }

    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(bottom = bottom).imePadding()) {
                Row(Modifier.padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (pasting) pasting = false else onDismiss() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.close))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(deck.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(Res.string.decklist_title), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val list = lines
                    if (!pasting && !list.isNullOrEmpty()) {
                        IconButton(onClick = { adding = true }) { Icon(Icons.Default.Add, stringResource(Res.string.add_card)) }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(Res.string.more_options)) }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text(stringResource(Res.string.share_list)) },
                                    leadingIcon = { Icon(Icons.Default.Share, null) },
                                    onClick = { menu = false; vm.shareText(DeckList.toText(list.map { it.entry }), deck.name) })
                                DropdownMenuItem(text = { Text(stringResource(Res.string.decklist_paste)) },
                                    onClick = { menu = false; pasting = true })
                                DropdownMenuItem(text = { Text(stringResource(Res.string.decklist_use_cards_short)) },
                                    onClick = { menu = false; confirmReplace = true })
                            }
                        }
                    }
                }
                val list = lines
                when {
                    list == null -> CircularProgressIndicator(Modifier.padding(24.dp).align(Alignment.CenterHorizontally))
                    pasting -> PasteList(vm, replaces = list.isNotEmpty(), onSaved = { entries ->
                        scope.launch { vm.setDeckList(deck.id, entries); pasting = false; addedMissing = false; reload++ }
                    })
                    list.isEmpty() -> EmptyList(deck, onUseCards = {
                        scope.launch { vm.setDeckList(deck.id, vm.deckContentsAsList(deck.id)); reload++ }
                    }, onPaste = { pasting = true }, onAdd = { adding = true })
                    else -> DeckListContent(list, currency, vm, addedMissing,
                        onAddMissing = { vm.addMissingToWishlist(list); addedMissing = true }, onChange = ::change,
                        onMove = { e, to -> scope.launch { vm.moveDeckListLine(deck.id, e, to); reload++ } })
                }
            }
        }
    }
    if (adding) AddToListDialog(vm, onAdd = { name ->
        adding = false
        val current = lines.orEmpty().firstOrNull { it.name == name && it.entry.section == DeckList.Section.MAIN }
        change(current?.entry?.copy(quantity = current.quantity + 1) ?: DeckList.Entry(name, DeckList.Section.MAIN, 1))
    }, onDismiss = { adding = false })
    if (confirmReplace) AlertDialog(
        onDismissRequest = { confirmReplace = false },
        text = { Text(stringResource(Res.string.decklist_replace_question)) },
        confirmButton = {
            TextButton(onClick = {
                confirmReplace = false
                scope.launch { vm.setDeckList(deck.id, vm.deckContentsAsList(deck.id)); addedMissing = false; reload++ }
            }) { Text(stringResource(Res.string.replace)) }
        },
        dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text(stringResource(Res.string.cancel)) } },
    )
    PlatformBackHandler(enabled = pasting) { pasting = false }
}

@Composable
private fun ColumnScope.EmptyList(deck: CollectionStore.Deck, onUseCards: () -> Unit, onPaste: () -> Unit, onAdd: () -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.decklist_empty), style = MaterialTheme.typography.bodyMedium)
        if (deck.cards > 0) Button(onClick = onUseCards, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(Res.string.decklist_use_cards, deck.cards))
        }
        OutlinedButton(onClick = onPaste, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.decklist_paste)) }
        OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
            Text(stringResource(Res.string.add_card))
        }
    }
}

@Composable
private fun ColumnScope.PasteList(vm: CollectionViewModel, replaces: Boolean, onSaved: (List<DeckList.Entry>) -> Unit) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<List<String>?>(null) }
    var parsed by remember { mutableStateOf<List<DeckList.Entry>>(emptyList()) }
    val openFile = rememberOpenDocument { uri ->
        scope.launch { runCatching { vm.readTextFile(uri) }.onSuccess { text = it } }
    }
    Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
        Text(stringResource(Res.string.decklist_paste_help) +
            (if (replaces) " " + stringResource(Res.string.decklist_paste_replaces) else ""),
            style = MaterialTheme.typography.bodySmall)
        TextInput(
            value = text, onValueChange = { text = it; failed = null },
            placeholder = { Text("Commander\n1 Krenko, Mob Boss\n\nDeck\n1 Sol Ring\n30 Mountain") },
            modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 8.dp),
        )
        failed?.let { f ->
            Text(stringResource(Res.string.decklist_not_found, f.size, f.take(5).joinToString(" · ")),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { openFile() }) { Text(stringResource(Res.string.open_file)) }
            if (failed != null && parsed.isNotEmpty()) {
                Button(onClick = { onSaved(parsed) }) { Text(stringResource(Res.string.decklist_save_anyway)) }
            } else {
                Button(
                    onClick = {
                        scope.launch {
                            working = true
                            val (entries, bad) = vm.parseDeckList(text)
                            working = false
                            if (bad.isEmpty()) onSaved(entries) else { parsed = entries; failed = bad.map { it.text } }
                        }
                    },
                    enabled = text.isNotBlank() && !working,
                ) { Text(stringResource(Res.string.save)) }
            }
            if (working) CircularProgressIndicator(Modifier.size(24.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.DeckListContent(
    lines: List<DeckList.Line>, currency: Currency, vm: CollectionViewModel, addedMissing: Boolean,
    onAddMissing: () -> Unit, onChange: (DeckList.Entry) -> Unit, onMove: (DeckList.Entry, DeckList.Section) -> Unit,
) {
    val played = lines.filter { it.entry.section != DeckList.Section.SIDE }
    val side = lines.filter { it.entry.section == DeckList.Section.SIDE }
    val wanted = lines.sumOf { it.quantity }
    val missing = lines.sumOf { it.missing }
    val missingCost = lines.filter { it.missing > 0 }.mapNotNull { l -> vm.catalogPrice(l.printing)?.let { it * l.missing } }
        .takeIf { it.isNotEmpty() }?.sum()
    val legalCards = remember(lines) {
        DeckCheck.Result(lines.filter { it.printing != null }.groupBy { it.name }.map { (name, same) ->
            DeckCheck.Line(name, same.first().printing!!, same.sumOf { it.quantity }, 0)
        }, emptyList()).legalFormats()
    }
    // Commander: además, todo dentro de la identidad de color del comandante.
    val offIdentity = remember(lines) { DeckList.outsideIdentity(lines).map { it.name }.distinct() }
    val legal = if (offIdentity.isEmpty()) legalCards else legalCards - "commander"
    val curve = remember(lines) { DeckList.curve(lines) }
    val average = remember(lines) { DeckList.averageCmc(lines) }

    LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp)) {
        item {
            Text(
                played.sumOf { it.quantity }.let { n -> pluralStringResource(Res.plurals.cards, n, n) } +
                    (if (side.isNotEmpty()) " · " + stringResource(Res.string.decklist_side_count, side.sumOf { it.quantity }) else ""),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            )
            Text(
                if (missing == 0) stringResource(Res.string.decklist_complete)
                else pluralStringResource(Res.plurals.decklist_status, missing, wanted - missing, wanted, missing) +
                    (missingCost?.let { " · " + stringResource(Res.string.decklist_missing_cost, formatPrice(it, currency)) } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                color = if (missing == 0) GAIN_COLOR else MaterialTheme.colorScheme.onSurface,
            )
            val elsewhere = lines.sumOf { it.elsewhere }
            if (elsewhere > 0) Text(pluralStringResource(Res.plurals.decklist_to_move, elsewhere, elsewhere), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary)
            Text(
                if (legal.isEmpty()) stringResource(Res.string.deck_legal_none)
                else stringResource(Res.string.deck_legal_in, legal.joinToString(", ", transform = Legality::displayName)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (offIdentity.isNotEmpty() && "commander" in legalCards) Text(
                stringResource(Res.string.decklist_off_identity, offIdentity.joinToString(", ")),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            )
            if (missing > 0) {
                Button(onClick = onAddMissing, enabled = !addedMissing, modifier = Modifier.padding(top = 8.dp)) {
                    Text(stringResource(if (addedMissing) Res.string.added_missing else Res.string.add_missing_to_wishlist))
                }
            }
            if (curve.any { it > 0 }) ManaCurve(curve, average)
            val kinds = played.groupBy { it.kind }.entries.sortedBy { it.key.ordinal }
            if (played.any { it.oracle != null }) FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                kinds.forEach { (k, ls) ->
                    Text("${stringResource(kindLabel(k))} ${ls.sumOf { it.quantity }}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        DeckList.Section.entries.forEach { section ->
            val inSection = lines.filter { it.entry.section == section }
            if (inSection.isEmpty()) return@forEach
            val groups = if (section == DeckList.Section.MAIN && inSection.any { it.oracle != null }) {
                inSection.groupBy { it.kind }.entries.sortedBy { it.key.ordinal }.map { (k, ls) -> kindLabel(k) to ls }
            } else listOf(sectionLabel(section) to inSection)
            groups.forEach { (title, ls) ->
                item(key = "h-$section-$title") {
                    Text(
                        "${stringResource(title)} (${ls.sumOf { it.quantity }})",
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )
                }
                items(ls.sortedWith(compareBy<DeckList.Line> { it.oracle?.cmc ?: 99.0 }.thenBy { it.name.lowercase() }),
                    key = { "${it.entry.section}-${it.name}" }) { l ->
                    DeckLineRow(l, onChange, onMove)
                    HorizontalDivider()
                }
            }
        }
    }
}

/** Barras de copias por valor de maná (0 a 7+). */
@Composable
private fun ManaCurve(curve: IntArray, average: Double?) {
    val max = curve.max().coerceAtLeast(1)
    Text(stringResource(Res.string.decklist_curve) + (average?.let { " · " + stringResource(Res.string.decklist_average, it.fixed(2).replace('.', ',')) } ?: ""),
        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
    Row(Modifier.fillMaxWidth().height(96.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        curve.forEachIndexed { cmc, n ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                if (n > 0) Text("$n", style = MaterialTheme.typography.labelSmall)
                Box(
                    Modifier.fillMaxWidth().height((64f * n / max).dp.coerceAtLeast(if (n > 0) 3.dp else 0.dp))
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                )
                Text(if (cmc == 7) "7+" else "$cmc", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun DeckLineRow(l: DeckList.Line, onChange: (DeckList.Entry) -> Unit, onMove: (DeckList.Entry, DeckList.Section) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().clickable { menu = true }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${l.quantity}", Modifier.width(28.dp), fontWeight = FontWeight.Bold)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(l.name, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    l.oracle?.manaCost?.takeIf { it.isNotEmpty() }?.let {
                        Text(" " + DeckList.shortCost(it), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
                val status = when {
                    l.missing == 0 && l.elsewhere == 0 -> null
                    l.missing == 0 -> stringResource(Res.string.decklist_elsewhere, l.elsewhere)
                    l.elsewhere > 0 -> stringResource(Res.string.decklist_elsewhere, l.elsewhere) + " · " +
                        pluralStringResource(Res.plurals.decklist_missing, l.missing, l.missing)
                    else -> pluralStringResource(Res.plurals.decklist_missing, l.missing, l.missing)
                }
                if (status != null) Text(status, style = MaterialTheme.typography.bodySmall,
                    color = if (l.missing > 0) LOSS_COLOR else MaterialTheme.colorScheme.tertiary)
            }
            if (l.missing == 0 && l.elsewhere == 0) {
                Icon(Icons.Default.Check, stringResource(Res.string.decklist_in_deck), Modifier.size(18.dp), tint = GAIN_COLOR)
            }
            IconButton(onClick = { onChange(l.entry.copy(quantity = l.quantity - 1)) }, Modifier.size(36.dp)) { Text("−") }
            IconButton(onClick = { onChange(l.entry.copy(quantity = l.quantity + 1)) }, Modifier.size(36.dp)) { Text("+") }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DeckList.Section.entries.filter { it != l.entry.section }.forEach { s ->
                DropdownMenuItem(text = { Text(stringResource(moveLabel(s))) }, onClick = {
                    menu = false
                    onMove(l.entry, s)
                })
            }
            DropdownMenuItem(text = { Text(stringResource(Res.string.decklist_remove), color = MaterialTheme.colorScheme.error) },
                onClick = { menu = false; onChange(l.entry.copy(quantity = 0)) })
        }
    }
}

/** Buscar una carta por nombre para añadirla a la lista. */
@Composable
private fun AddToListDialog(vm: CollectionViewModel, onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(query) {
        if (query.trim().length < 2) { found = emptyList(); return@LaunchedEffect }
        delay(200)
        found = vm.searchNames(query).take(8)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.add_card)) },
        text = {
            Column {
                OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    placeholder = { Text(stringResource(Res.string.decklist_search)) }, modifier = Modifier.fillMaxWidth())
                found.forEach { name ->
                    Text(name, Modifier.fillMaxWidth().clickable { onAdd(name) }.padding(vertical = 10.dp))
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

private fun sectionLabel(s: DeckList.Section): StringResource = when (s) {
    DeckList.Section.COMMANDER -> Res.string.section_commander
    DeckList.Section.MAIN -> Res.string.section_main
    DeckList.Section.SIDE -> Res.string.section_side
}

private fun moveLabel(s: DeckList.Section): StringResource = when (s) {
    DeckList.Section.COMMANDER -> Res.string.decklist_move_commander
    DeckList.Section.MAIN -> Res.string.decklist_move_main
    DeckList.Section.SIDE -> Res.string.decklist_move_side
}

private fun kindLabel(k: DeckList.Kind): StringResource = when (k) {
    DeckList.Kind.CREATURE -> Res.string.kind_creature
    DeckList.Kind.PLANESWALKER -> Res.string.kind_planeswalker
    DeckList.Kind.BATTLE -> Res.string.kind_battle
    DeckList.Kind.INSTANT -> Res.string.kind_instant
    DeckList.Kind.SORCERY -> Res.string.kind_sorcery
    DeckList.Kind.ARTIFACT -> Res.string.kind_artifact
    DeckList.Kind.ENCHANTMENT -> Res.string.kind_enchantment
    DeckList.Kind.LAND -> Res.string.kind_land
    DeckList.Kind.OTHER -> Res.string.kind_other
}
