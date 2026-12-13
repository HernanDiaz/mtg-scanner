package com.hernan.mtgscanner.ui

import androidx.compose.material.icons.filled.Add
import org.jetbrains.compose.resources.StringResource
import com.hernan.mtgscanner.data.CollectionGroup
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Warning
import androidx.compose.foundation.clickable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import com.hernan.mtgscanner.data.formatDateTime
import io.ktor.http.encodeURLParameter
import okio.Path.Companion.toPath
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.hernan.mtgscanner.data.CardDetails
import com.hernan.mtgscanner.data.CardPrinting
import com.hernan.mtgscanner.data.CollectionStore
import com.hernan.mtgscanner.data.Currency

/** Lo que la ficha lee de la colección: precios guardados, copias de la carta y fotos de las copias. */
/** [photos]: las fotos de las copias (ver CardPhotos), de la más reciente a la más antigua. */
class CardSheet(val prices: CollectionStore.StoredPrices?, val copiesOfCard: Int, val photos: List<CopyPhoto> = emptyList())

/** La foto de una copia ([entryId]) y el grupo en que está, para saber de qué estado es. */
data class CopyPhoto(val path: String, val entryId: Long, val group: CollectionGroup)

/**
 * Ficha de una carta: imagen grande, precios, texto, legalidad y enlaces. Si se abre
 * desde la colección, también sus copias ([groups]), cada grupo con su botón de editar.
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
fun CardDetailDialog(
    printing: CardPrinting,
    /** Las copias de esta impresión, por grupos (estado, idioma, foil, mazo); vacío = fuera de la colección. */
    groups: List<CollectionGroup> = emptyList(),
    deckName: (Long?) -> String? = { null },
    currency: Currency,
    loadSheet: suspend () -> CardSheet,
    loadDetails: suspend () -> CardDetails?,
    /** Editar las copias de un grupo. */
    /** Editar las copias de un grupo; con la copia de la foto tocada ya elegida, si se tocó una. */
    onEditGroup: (CollectionGroup, photoEntryId: Long?) -> Unit = { _, _ -> },
    /** Añadir una copia más a la lista de deseos; null = sin botón. */
    onAddWish: (() -> Unit)? = null,
    /** Añadir otra copia a la colección, como la de este grupo; null = sin botón. */
    onAddCopy: ((CollectionGroup) -> Unit)? = null,
    /** Informar de que la carta está mal reconocida (ver reportWrongCard); null = sin botón. */
    onReportWrong: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var sheet by remember(printing.id, groups) { mutableStateOf<CardSheet?>(null) }
    var details by remember(printing.id) { mutableStateOf<CardDetails?>(null) }
    var detailsState by remember(printing.id) { mutableStateOf(DetailsState.LOADING) }
    LaunchedEffect(printing.id, groups) { sheet = loadSheet() }
    LaunchedEffect(printing.id) {
        details = loadDetails()
        detailsState = if (details == null) DetailsState.OFFLINE else DetailsState.READY
    }
    val uriHandler = LocalUriHandler.current
    fun open(url: String) = runCatching { uriHandler.openUri(url) }

    // Dentro del diálogo no llegan los márgenes de las barras del sistema: se miden fuera. El
    // diálogo empieza bajo la barra de estado pero mide toda la pantalla: sobra también ese alto.
    val bottomBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(bottom = bottomBar)) {
                var bigImage by remember(printing.id) { mutableStateOf(false) }
                val twoFaced = (details?.faces?.size ?: 0) > 1
                // Pestañas: tus copias (si la tienes), precios y el texto de la carta.
                val tabs = buildList { if (groups.isNotEmpty()) add(SheetTab.COPIES); add(SheetTab.PRICES); add(SheetTab.CARD) }
                var tab by remember(printing.id, groups.isNotEmpty()) { mutableStateOf(tabs.first()) }

                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
                    // Cabecera: la imagen pequeña (se amplía al tocarla), el nombre y el precio.
                    Row(verticalAlignment = Alignment.Top) {
                        Box(Modifier.width(104.dp).aspectRatio(63f / 88f).clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant).clickable { bigImage = true }) {
                            AsyncImage(model = printing.normalImageUrl, contentDescription = printing.name,
                                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Row(verticalAlignment = Alignment.Top) {
                                Text(printing.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f))
                                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Default.Close, stringResource(Res.string.close))
                                }
                            }
                            Text(
                                listOfNotNull(printing.setName, "${printing.setCode.uppercase()} #${printing.collectorNumber}",
                                    printing.releasedAt?.take(4), printing.rarity?.let { rarityLabel(it) }).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val foil = groups.firstOrNull()?.foil ?: false
                            val unit = groups.firstOrNull()?.unitPrice ?: printing.prices.of(currency, foil)
                            Text(formatPrice(unit, currency), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 8.dp))
                            // Con una sola copia, el total es el mismo precio de arriba.
                            if (groups.sumOf { it.quantity } > 1) {
                                val n = groups.sumOf { it.quantity }
                                val total = groups.sumOf { (it.unitPrice ?: 0.0) * it.quantity }
                                Text("${cardsLabel(n)} = ${formatPrice(total, currency)}", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }

                    TabRow(selectedTabIndex = tabs.indexOf(tab), modifier = Modifier.padding(top = 12.dp)) {
                        tabs.forEach { t ->
                            Tab(selected = t == tab, onClick = { tab = t }, text = {
                                Text(when (t) {
                                    SheetTab.COPIES -> stringResource(Res.string.tab_copies, groups.sumOf { it.quantity })
                                    SheetTab.PRICES -> stringResource(Res.string.prices)
                                    SheetTab.CARD -> stringResource(Res.string.tab_card)
                                }, maxLines = 2, textAlign = TextAlign.Center)
                            })
                        }
                    }

                    when (tab) {
                        SheetTab.COPIES -> {
                            val photos = sheet?.photos.orEmpty()
                            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                groups.forEach { g ->
                                    // Cada grupo con sus fotos debajo: así se ve de qué estado es cada una.
                                    OutlinedCard(Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(horizontal = 8.dp)) {
                                            CopiesRow(g, deckName(g.deckId), currency, onClick = { onEditGroup(g, null) })
                                            val mine = photos.filter { it.group == g }
                                            if (mine.isNotEmpty()) {
                                                Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    mine.forEach { ph ->
                                                        AsyncImage(
                                                            model = ph.path.toPath(), contentDescription = stringResource(Res.string.your_photo),
                                                            contentScale = ContentScale.Fit,
                                                            modifier = Modifier.height(110.dp).clip(RoundedCornerShape(6.dp))
                                                                .clickable { onEditGroup(g, ph.entryId) },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                if (photos.isNotEmpty()) {
                                    Text(stringResource(Res.string.photo_tap_hint), style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                // "Tengo otra igual": sin esto había que buscarla y añadirla otra vez.
                                if (onAddCopy != null && groups.isNotEmpty()) {
                                    OutlinedButton(onClick = { onAddCopy(groups.first()) }) {
                                        Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp))
                                        Text(stringResource(Res.string.add_copy))
                                    }
                                }
                                sheet?.copiesOfCard?.takeIf { it > groups.sumOf { g -> g.quantity } }?.let {
                                    Text(stringResource(Res.string.copies_of_card, it), style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        SheetTab.PRICES -> Column(Modifier.padding(top = 12.dp)) {
                            val p = sheet?.prices
                            if (sheet == null) {
                                CircularProgressIndicator(Modifier.size(24.dp))
                            } else {
                                PriceTable(p, printing, currency)
                                Text(
                                    if (p == null || p.updatedAt == 0L) stringResource(Res.string.prices_from_catalog)
                                    else stringResource(Res.string.prices_updated_at, formatDateTime(p.updatedAt)),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                        // Texto y legalidad (de Scryfall, con conexión)
                        SheetTab.CARD -> Column(Modifier.padding(top = 12.dp)) {
                            when (detailsState) {
                                DetailsState.LOADING -> CircularProgressIndicator(Modifier.size(24.dp))
                                DetailsState.OFFLINE -> Text(stringResource(Res.string.details_offline), style = MaterialTheme.typography.bodySmall)
                                DetailsState.READY -> details?.let { d ->
                                    d.faces.forEachIndexed { i, f ->
                                        if (i > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp))
                                        FaceText(f, showName = d.faces.size > 1)
                                    }
                                    Section(stringResource(Res.string.legality))
                                    Legalities(d.legalities)
                                }
                            }
                        }
                    }
                }

                // Acciones, siempre a mano.
                HorizontalDivider()
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        open(details?.cardmarketUrl
                            ?: "https://www.cardmarket.com/en/Magic/Products/Search?searchString=" + printing.name.encodeURLParameter())
                    }, contentPadding = ACTION_PADDING) { Text("Cardmarket") }
                    OutlinedButton(onClick = {
                        open(details?.scryfallUrl ?: "https://scryfall.com/card/${printing.setCode}/${printing.collectorNumber.encodeURLParameter()}")
                    }, contentPadding = ACTION_PADDING) { Text("Scryfall") }
                    onAddWish?.let { add ->
                        var done by remember(printing.id) { mutableStateOf(false) }
                        OutlinedButton(onClick = { add(); done = true }, enabled = !done, contentPadding = ACTION_PADDING) {
                            Icon(if (done) Icons.Default.Check else Icons.Default.FavoriteBorder, null, Modifier.size(18.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(stringResource(if (done) Res.string.added_to_wishlist_short else Res.string.wishlist_short))
                        }
                    }
                    onReportWrong?.let {
                        OutlinedButton(onClick = it, contentPadding = ACTION_PADDING) {
                            Icon(Icons.Default.Email, null, Modifier.size(18.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(stringResource(Res.string.report_short))
                        }
                    }
                }

                if (bigImage) {
                    Dialog(onDismissRequest = { bigImage = false }) {
                        Column(Modifier.clickable { bigImage = false }) { CardImage(printing, twoFaced) }
                    }
                }
            }
        }
    }
}

private enum class SheetTab { COPIES, PRICES, CARD }

private val ACTION_PADDING = PaddingValues(horizontal = 12.dp, vertical = 8.dp)

private enum class DetailsState { LOADING, READY, OFFLINE }

/** Un grupo de copias en la ficha: "15  NM · Español · Foil", su mazo, su valor y el lápiz para editarlo. */
@Composable
private fun CopiesRow(g: CollectionGroup, deckName: String?, currency: Currency, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${g.quantity}", Modifier.widthIn(min = 40.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Column(Modifier.weight(1f)) {
            Text(copyLabel(g), style = MaterialTheme.typography.bodyLarge)
            deckName?.let {
                Text(stringResource(Res.string.deck_named, it), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
            }
            if (g.forTrade) {
                Text(stringResource(Res.string.for_trade), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
            // Lo pagado y lo que se gana o pierde con estas copias.
            g.paidUnit?.let { paid ->
                val now = g.unitPrice
                val gain = now?.let { (it - paid) * g.paidCount }
                Text(stringResource(Res.string.paid_line, formatPrice(paid, currency)) +
                    (gain?.let { " · " + signedPrice(it, currency) } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        gain == null -> MaterialTheme.colorScheme.onSurfaceVariant
                        gain >= 0 -> GAIN_COLOR
                        else -> LOSS_COLOR
                    })
            }
            if (g.needsReview) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, null, Modifier.size(14.dp), tint = Color(0xFFFFB74D))
                    Text(" " + stringResource(Res.string.pending_review), style = MaterialTheme.typography.bodySmall, color = Color(0xFFFFB74D))
                }
            }
        }
        Text(formatPrice(g.unitPrice?.times(g.quantity), currency), fontWeight = FontWeight.Bold)
        Icon(Icons.Default.Edit, stringResource(Res.string.edit_copies), Modifier.padding(start = 12.dp, end = 4.dp).size(20.dp),
            tint = MaterialTheme.colorScheme.primary)
    }
}

/** "NM · Inglés · Foil", y el mazo si se da. */
@Composable
fun copyLabel(g: CollectionGroup, deckName: String? = null): String =
    listOfNotNull(g.condition, languageName(g.lang), stringResource(Res.string.foil).takeIf { g.foil }, deckName).joinToString(" · ")

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
}

/** Imagen grande; en las cartas de dos caras, un botón para ver la otra. */
@Composable
private fun CardImage(printing: CardPrinting, twoFaced: Boolean) {
    var back by remember(printing.id) { mutableStateOf(false) }
    var hasBack by remember(printing.id) { mutableStateOf(true) }
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(63f / 88f).clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant, shape)) {
            AsyncImage(
                model = if (back) printing.normalImageUrl.replace("/front/", "/back/") else printing.normalImageUrl,
                contentDescription = printing.name,
                contentScale = ContentScale.Fit,
                // Las cartas partidas o con aventura tienen dos caras pero una sola imagen.
                onError = { if (back) { back = false; hasBack = false } },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (twoFaced && hasBack) {
            TextButton(onClick = { back = !back }) { Text(stringResource(Res.string.flip_card)) }
        }
    }
}

/** Precios de Cardmarket (normal y foil) y de TCGplayer. */
@Composable
private fun PriceTable(p: CollectionStore.StoredPrices?, printing: CardPrinting, currency: Currency) {
    // Sin precios guardados todavía, los del catálogo.
    val trend = p?.eur ?: printing.prices.eur
    val trendFoil = p?.eurFoil ?: printing.prices.eurFoil
    val rows = listOf(
        stringResource(Res.string.price_trend) to (trend to trendFoil),
        stringResource(Res.string.price_low) to (p?.eurLow to p?.eurLowFoil),
        stringResource(Res.string.price_avg30) to (p?.eurAvg30 to p?.eurAvg30Foil),
        "TCGplayer" to ((p?.usd ?: printing.prices.usd) to (p?.usdFoil ?: printing.prices.usdFoil)),
    )
    Column {
        Row {
            Text("", Modifier.weight(1.4f))
            Text(stringResource(Res.string.normal), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            Text(stringResource(Res.string.foil), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
        }
        rows.forEachIndexed { i, (label, v) ->
            val cur = if (i == rows.lastIndex) Currency.USD else Currency.EUR
            Row(Modifier.padding(vertical = 3.dp)) {
                Text(label, Modifier.weight(1.4f), style = MaterialTheme.typography.bodyMedium)
                Text(formatPrice(v.first, cur), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Text(formatPrice(v.second, cur), Modifier.weight(1f), fontWeight = FontWeight.Bold)
            }
        }
        if (p != null && p.eurLow == null && p.eurAvg30 == null) {
            Text(stringResource(Res.string.cardmarket_guide_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FaceText(f: CardDetails.Face, showName: Boolean) {
    if (showName) Text(f.name, fontWeight = FontWeight.Bold)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(f.typeLine.orEmpty(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f))
        f.manaCost?.let { ManaCost(it) }
    }
    f.oracleText?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp)) }
    f.flavorText?.let {
        Text(it, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
    }
    val stats = when {
        f.power != null && f.toughness != null -> "${f.power}/${f.toughness}"
        f.loyalty != null -> stringResource(Res.string.loyalty, f.loyalty)
        else -> null
    }
    stats?.let { Text(it, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp)) }
    f.artist?.let { Text(stringResource(Res.string.artist, it), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)) }
}

/** "{2}{W}{W}" como símbolos de maná: círculos del color de cada uno. */
@Composable
private fun ManaCost(cost: String) {
    val symbols = Regex("\\{([^}]+)\\}").findAll(cost).map { it.groupValues[1] }.toList()
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        symbols.forEach { sym ->
            val fill = when (sym.firstOrNull { it in "WUBRG" }?.takeIf { sym.length == 1 || '/' in sym }) {
                'W' -> Color(0xFFF8F1D8)
                'U' -> Color(0xFFAAD3F0)
                'B' -> Color(0xFFBDB3AE)
                'R' -> Color(0xFFF2A68C)
                'G' -> Color(0xFF9CD3AE)
                else -> Color(0xFFCBC3BE)
            }
            Box(Modifier.size(20.dp).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
                Text(sym.replace("/", ""), color = Color.Black, style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Legalities(legal: Map<String, String>) {
    Column {
        CardDetails.FORMATS.forEach { format ->
            val status = legal[format] ?: return@forEach
            val (label, color) = when (status) {
                "legal" -> stringResource(Res.string.legal) to Color(0xFF2F8F4E)
                "banned" -> stringResource(Res.string.banned) to Color(0xFFD9443A)
                "restricted" -> stringResource(Res.string.restricted) to Color(0xFFE0A030)
                else -> stringResource(Res.string.not_legal) to MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(format.replaceFirstChar { it.uppercase() }, Modifier.weight(1f))
                Box(Modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.2f)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                    Text(label, color = color, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
internal fun rarityLabel(r: String) = when (r) {
    "common" -> stringResource(Res.string.rarity_common)
    "uncommon" -> stringResource(Res.string.rarity_uncommon)
    "rare" -> stringResource(Res.string.rarity_rare)
    "mythic" -> stringResource(Res.string.rarity_mythic)
    else -> r
}
