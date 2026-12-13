package com.hernan.mtgscanner.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.background
import androidx.compose.material3.AlertDialog
import com.hernan.mtgscanner.data.Currency
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AssistChip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.filled.ArrowDropDown
import com.hernan.mtgscanner.data.CONDITIONS
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GeoSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hernan.mtgscanner.scan.FrameRecognizer
import com.hernan.mtgscanner.scan.GuideRegion

@Composable
fun ScannerScreen(vm: ScannerViewModel = LocalServices.current.let { s -> viewModel { ScannerViewModel(s) } }) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val recognizer by vm.recognizer.collectAsStateWithLifecycle()
    val currency by vm.settings.currency.collectAsStateWithLifecycle()
    val testingPref by vm.settings.testPhotos.collectAsStateWithLifecycle()
    val testing = testingPref && vm.hasTestPhotos
    var choosingDeck by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<com.hernan.mtgscanner.data.CardPrinting?>(null) }
    var pickingEdition by remember { mutableStateOf(false) }
    var showSession by remember { mutableStateOf(false) }
    if (showSession) {
        SessionDialog(ui.session, currency, onOpen = { showSession = false; detail = it }, onNew = { vm.newSession(); showSession = false },
            onDismiss = { showSession = false })
    }

    // El OCR solo mira dentro del marco guía; necesita saber cómo se ve la cámara.
    Box(Modifier.fillMaxSize().background(Color.Black).onSizeChanged { vm.viewSize = it.width to it.height }) {
        recognizer?.let { CameraView(vm, it, ui.torch) }
        CardGuide()

        // Arriba: total de la colección y lo que está leyendo el OCR.
        Column(
            Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).padding(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(cardsLabel(ui.summary.cards), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                Text(formatPrice(ui.summary.total, currency), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold)
            }
            Text(
                if (ui.loading) stringResource(Res.string.loading_catalog) else ui.reading ?: stringResource(Res.string.point_at_card),
                style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            // Lo escaneado en esta sesión: tocarlo muestra la lista.
            if (ui.session.isNotEmpty()) {
                val value = ui.session.sumOf { it.printing.prices.of(currency, it.foil) ?: 0.0 }
                AssistChip(
                    onClick = { showSession = true },
                    label = { Text(stringResource(Res.string.this_session, cardsLabel(ui.session.size), formatPrice(value, currency))) },
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        if (ui.loading) CircularProgressIndicator(Modifier.align(Alignment.Center))

        // Abajo: última carta añadida, deshacer y opciones.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp)) {
            ui.lastAdded?.let { added ->
                LastAddedCard(added, currency, onEdition = { pickingEdition = true }, onCondition = vm::setLastCondition, onReport = vm::reportLast,
                    onUndo = vm::undo, onOpen = { detail = added.printing })
            }
            Spacer(Modifier.size(8.dp))
            // Modo de prueba: cuántas fotos van y guardar la de una carta que no reconoce.
            if (testing) {
                // Cuánto tarda cada fotograma (medida técnica, sin traducir).
                ui.timing?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.padding(bottom = 4.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                    Text(
                        pluralStringResource(Res.plurals.test_photos_count, ui.testPhotoCount, ui.testPhotoCount),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.background(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.shapes.small)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    Spacer(Modifier.weight(1f))
                    FilledTonalButton(onClick = vm::captureFrame) { Text(stringResource(Res.string.test_photos_capture)) }
                }
            }
            // Fondo oscuro propio: sobre una imagen clara (una mesa blanca) no se leían.
            val chipColors = FilterChipDefaults.filterChipColors(
                containerColor = Color.Black.copy(alpha = 0.65f), labelColor = Color.White,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = ui.foil, onClick = vm::toggleFoil, label = { Text(stringResource(Res.string.foil)) }, colors = chipColors)
                FilterChip(selected = ui.torch, onClick = vm::toggleTorch, label = { Text(stringResource(Res.string.torch)) }, colors = chipColors)
                FilterChip(
                    selected = ui.scanDeck != null, onClick = { choosingDeck = true }, colors = chipColors,
                    label = {
                        // "Sin mazo" a secas parecía un aviso; así se ve que es a dónde van las cartas.
                        Text(ui.scanDeck?.let { stringResource(Res.string.deck_named, it.name) } ?: stringResource(Res.string.deck_none),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                )
            }
        }
    }

    detail?.let { p ->
        CardDetailDialog(
            printing = p, currency = currency,
            loadSheet = { vm.cardSheet(p) }, loadDetails = { vm.cardDetails(p.id) },
            onDismiss = { detail = null },
        )
    }
    val last = ui.lastAdded
    if (pickingEdition && last != null) {
        PrintingPicker(
            title = last.printing.name, subtitle = null,
            load = { vm.editionOptions(last) }, photos = { vm.lastPhotos() },
            currentId = last.printing.id, currency = currency, foil = last.foil, lang = last.lang,
            onLangChange = vm::setLastLanguage,
            onConfirm = if (last.needsReview) { { vm.confirmLast(); pickingEdition = false } } else null,
            onPick = { vm.changeLastEdition(it); pickingEdition = false },
            onDismiss = { pickingEdition = false },
        )
    } else if (pickingEdition) {
        pickingEdition = false // se deshizo mientras tanto
    }
    if (choosingDeck) {
        ScanDeckDialog(
            decks = ui.decks, current = ui.scanDeck?.id,
            onPick = { vm.setScanDeck(it); choosingDeck = false },
            onCreate = { vm.createScanDeck(it); choosingDeck = false },
            onDismiss = { choosingDeck = false },
        )
    }
}

/** Elegir el mazo al que irán las cartas que se escaneen. */
@Composable
private fun ScanDeckDialog(
    decks: List<com.hernan.mtgscanner.data.CollectionStore.Deck>, current: Long?,
    onPick: (Long?) -> Unit, onCreate: (String) -> Unit, onDismiss: () -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.scan_deck_question)) },
        text = {
            Column {
                Text((if (current == null) "✓ " else "") + stringResource(Res.string.no_deck),
                    Modifier.fillMaxWidth().clickable { onPick(null) }.padding(vertical = 12.dp))
                decks.forEach { d ->
                    Text((if (d.id == current) "✓ " else "") + stringResource(Res.string.deck_with_count, d.name, d.cards),
                        Modifier.fillMaxWidth().clickable { onPick(d.id) }.padding(vertical = 12.dp))
                }
                TextInput(
                    value = newName, onValueChange = { newName = it }, singleLine = true,
                    label = { Text(stringResource(Res.string.or_new_deck)) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onCreate(newName) }, enabled = newName.isNotBlank()) { Text(stringResource(Res.string.create)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** Edición dudosa: naranja, como en la colección. */
private val DOUBTFUL = Color(0xFFFFB74D)

/**
 * La última carta añadida: foto, edición, precio y, debajo, elegir otra edición, avisar de
 * que está mal reconocida (correo con la foto) o deshacer. Si la edición es dudosa, el
 * marco y el botón de la edición van en naranja. Al tocarla se abre su ficha.
 */
@Composable
private fun LastAddedCard(
    added: AddedCard, currency: com.hernan.mtgscanner.data.Currency,
    onEdition: () -> Unit, onCondition: (String) -> Unit, onReport: () -> Unit, onUndo: () -> Unit, onOpen: () -> Unit,
) {
    val p = added.printing
    val doubtful = added.needsReview
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface,
        border = if (doubtful) BorderStroke(2.dp, DOUBTFUL) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CardThumb(p.smallImageUrl, 84.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${p.setName} · #${p.collectorNumber}", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // El estado se ve con la carta en la mano: se cambia aquí, solo para esta copia.
                        Box {
                            var open by remember { mutableStateOf(false) }
                            Surface(
                                onClick = { open = true }, shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            ) {
                                Row(Modifier.padding(start = 6.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(added.condition, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    Icon(Icons.Default.ArrowDropDown, stringResource(Res.string.condition_label), Modifier.size(18.dp))
                                }
                            }
                            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                CONDITIONS.forEach { c ->
                                    DropdownMenuItem(text = { Text(c, fontWeight = if (c == added.condition) FontWeight.Bold else null) },
                                        onClick = { open = false; onCondition(c) })
                                }
                            }
                        }
                        Text(" · ${added.lang.uppercase()}${if (added.foil) " · Foil" else ""}", style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (added.wished) {
                        Text(stringResource(Res.string.was_on_wishlist), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
                Text(formatPrice(p.prices.of(currency, added.foil), currency), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold)
            }
            if (doubtful) {
                Row(
                    Modifier.padding(top = 10.dp).fillMaxWidth()
                        .background(DOUBTFUL.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Warning, null, Modifier.size(16.dp), tint = DOUBTFUL)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(Res.string.doubtful_edition), style = MaterialTheme.typography.bodySmall, color = DOUBTFUL)
                }
            }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val buttonPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                if (doubtful) {
                    Button(
                        onClick = onEdition, modifier = Modifier.weight(1.2f), contentPadding = buttonPadding,
                        colors = ButtonDefaults.buttonColors(containerColor = DOUBTFUL, contentColor = Color.Black),
                    ) { ActionLabel(Icons.Default.Edit, stringResource(Res.string.choose_edition)) }
                } else {
                    OutlinedButton(onClick = onEdition, modifier = Modifier.weight(1f), contentPadding = buttonPadding) {
                        ActionLabel(Icons.Default.Edit, stringResource(Res.string.edition_short))
                    }
                }
                // Carta equivocada: correo con la foto del escaneo (ver reportWrongCard).
                OutlinedButton(onClick = onReport, modifier = Modifier.weight(1f), contentPadding = buttonPadding) {
                    ActionLabel(Icons.Default.Email, stringResource(Res.string.report_short))
                }
                OutlinedButton(onClick = onUndo, modifier = Modifier.weight(1f), contentPadding = buttonPadding) {
                    ActionLabel(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.undo))
                }
            }
        }
    }
}

@Composable
private fun ActionLabel(icon: ImageVector, text: String) {
    Icon(icon, null, Modifier.size(18.dp))
    Spacer(Modifier.width(4.dp))
    Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
}

/** Marco con proporción de carta (63×88 mm): solo se lee el texto de dentro. */
@Composable
private fun CardGuide() {
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width * GuideRegion.WIDTH_FRACTION
        val h = w * GuideRegion.CARD_ASPECT
        val topLeft = Offset((size.width - w) / 2, (size.height - h) / 2)
        drawRoundRect(
            color = Color.White.copy(alpha = 0.6f), topLeft = topLeft, size = GeoSize(w, h),
            cornerRadius = CornerRadius(w * 0.05f), style = Stroke(width = 2.dp.toPx()),
        )
    }
}

/**
 * La cámara a pantalla completa, con su OCR: cada fotograma se reconoce con [recognizer]
 * y se pasa a [ScannerViewModel.onFrame]. Pide el permiso de la cámara si hace falta
 * (mientras, muestra [CameraPermissionNeeded]). Android: CameraX + ML Kit; iPhone:
 * AVFoundation + Vision.
 */
@Composable
expect fun CameraView(vm: ScannerViewModel, recognizer: FrameRecognizer, torch: Boolean)

/**
 * Sin permiso para la cámara. Con [onRequest]: explicación y botón; el permiso solo se pide
 * cuando el usuario lo toca, nunca al abrir la app. Sin él (denegado en iPhone): solo un texto
 * informativo, sin insistir ni abrir Ajustes (norma 5.1.1 de Apple), y la alternativa de
 * añadir cartas a mano.
 */
@Composable
fun CameraPermissionNeeded(onRequest: (() -> Unit)?, onOpenSettings: (() -> Unit)? = null) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (onRequest != null) {
            Text(stringResource(Res.string.camera_needed), textAlign = TextAlign.Center)
            Spacer(Modifier.size(12.dp))
            Button(onClick = onRequest) { Text(stringResource(Res.string.camera_start)) }
        } else {
            Text(stringResource(Res.string.camera_denied), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                color = Color.White.copy(alpha = 0.85f))
            // En Android, denegado del todo: el permiso solo se puede dar en los ajustes del sistema.
            if (onOpenSettings != null) {
                Spacer(Modifier.size(12.dp))
                Button(onClick = onOpenSettings) { Text(stringResource(Res.string.open_settings)) }
            }
        }
    }
}

/**
 * Zoom de la cámara al escanear. Sin zoom, para llenar el marco guía la carta queda a
 * ~8 cm: más cerca de lo que enfoca la mayoría de móviles, y la línea de edición y número
 * sale borrosa. Con zoom se sostiene a ~15 cm, enfocada, y sin perder detalle (el sensor
 * tiene mucha más resolución que la imagen que se analiza). No más de ~2x: algunos móviles
 * pasan ahí al teleobjetivo, que no enfoca de cerca.
 */
const val SCAN_ZOOM = 1.7f

/** Lo escaneado en esta sesión, con su valor; "Empezar de nuevo" pone el contador a cero. */
@Composable
private fun SessionDialog(
    cards: List<AddedCard>,
    currency: Currency,
    onOpen: (com.hernan.mtgscanner.data.CardPrinting) -> Unit,
    onNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    val value = cards.sumOf { it.printing.prices.of(currency, it.foil) ?: 0.0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.this_session, cardsLabel(cards.size), formatPrice(value, currency))) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(cards, key = { it.entryId }) { c ->
                    Row(Modifier.fillMaxWidth().clickable { onOpen(c.printing) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.printing.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${c.printing.setCode.uppercase()} #${c.printing.collectorNumber} · ${c.condition} · ${c.lang.uppercase()}" +
                                if (c.foil) " · Foil" else "", style = MaterialTheme.typography.bodySmall)
                        }
                        Text(formatPrice(c.printing.prices.of(currency, c.foil), currency), fontWeight = FontWeight.Bold)
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
        dismissButton = { OutlinedButton(onClick = onNew) { Text(stringResource(Res.string.new_session)) } },
    )
}
