package com.hernan.mtgscanner.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hernan.mtgscanner.data.CardPrinting
import com.hernan.mtgscanner.data.CollectionFilter
import com.hernan.mtgscanner.data.CollectionGroup
import com.hernan.mtgscanner.data.CollectionStore
import com.hernan.mtgscanner.data.Currency
import com.hernan.mtgscanner.scan.FrameRecognizer
import com.hernan.mtgscanner.scan.PagePhoto
import com.hernan.mtgscanner.scan.readPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Una carta de la página fotografiada. */
data class PageSlot(
    val index: Int,
    val row: Int,
    val col: Int,
    /** La impresión reconocida; null si no se pudo leer. */
    val printing: CardPrinting?,
    /** La edición es segura (si no, se puede corregir como en el escáner). */
    val exact: Boolean,
    val lang: String,
    /** Miniatura de la carta recortada de la foto (JPEG). */
    val photo: ByteArray,
    /** Ilustración fotografiada (empaquetada), para ordenar las ediciones por parecido. */
    val art: ByteArray?,
    /** Me interesa (para un cambio). */
    val selected: Boolean = false,
    /** Ya se añadió a la colección. */
    val added: Boolean = false,
) {
    val name get() = printing?.name
}

data class BinderUi(
    val currency: Currency = Currency.EUR,
    /** Leyendo la foto: cartas hechas / total (total 0 = aún con el OCR de la foto entera). */
    val progress: Pair<Int, Int>? = null,
    val slots: List<PageSlot> = emptyList(),
    /** Se hizo la foto pero no se encontró ninguna carta. */
    val nothingFound: Boolean = false,
    /** Copias que ya tienes de cada nombre de la página. */
    val owned: Map<String, Int> = emptyMap(),
    /** Nombres de la página que están en tu lista de deseos. */
    val wished: Set<String> = emptySet(),
    /** Tus cartas para cambio, para proponer qué ofrecer. */
    val tradeCards: List<CollectionGroup> = emptyList(),
) {
    fun price(s: PageSlot): Double? = s.printing?.prices?.of(currency, foil = false)
    val total get() = slots.sumOf { price(it) ?: 0.0 }
    val selected get() = slots.filter { it.selected && it.printing != null }
    val selectedTotal get() = selected.sumOf { price(it) ?: 0.0 }
    val toAdd get() = slots.count { it.printing != null && !it.added }
}

/**
 * Páginas de carpeta (función en pruebas): una foto de varias cartas a la vez para ver qué hay,
 * cuánto vale y qué te interesa, añadirlas a tu colección o preparar un cambio.
 */
class BinderViewModel(private val app: AppServices) : ViewModel() {
    private val store = app.collection
    private val settings = app.settings

    private val _ui = MutableStateFlow(BinderUi())
    val ui: StateFlow<BinderUi> = _ui

    private var recognizer: FrameRecognizer? = null

    init {
        viewModelScope.launch {
            combine(store.version, settings.currency, settings.priceKind) { _, c, k -> c to k }.collect { (currency, kind) ->
                val (owned, wished, trade) = withContext(Dispatchers.IO) {
                    Triple(
                        store.ownedByName(),
                        store.wishlist(currency, kind).map { it.name }.toSet(),
                        store.groups(currency, CollectionFilter(forTrade = true), CollectionStore.Sort.VALUE, kind),
                    )
                }
                _ui.update { it.copy(currency = currency, owned = owned, wished = wished, tradeCards = trade) }
            }
        }
    }

    /** Lee una foto de página (null = se canceló). */
    fun onPhoto(photo: PagePhoto?) {
        photo ?: return
        _ui.update { it.copy(progress = 0 to 0, slots = emptyList(), nothingFound = false) }
        viewModelScope.launch(Dispatchers.Default) {
            val recognizer = recognizer ?: app.catalog.await().let { c ->
                FrameRecognizer(c.names, c.setCodes, c::printingsOf, c::bySetAndNumber, c::art, c.symbols,
                    c::nameLanguages, c::setLanguages, c::searchArt)
            }.also { recognizer = it }
            val cards = runCatching {
                readPage(photo, recognizer) { done, total -> _ui.update { it.copy(progress = done to total) } }
            }.getOrDefault(emptyList())
            val slots = cards.mapIndexed { i, c ->
                PageSlot(
                    index = i, row = c.row, col = c.col,
                    printing = c.result?.printing, exact = c.result?.exact ?: false, lang = c.result?.lang ?: "en",
                    photo = runCatching { photo.jpeg(c.region) }.getOrDefault(ByteArray(0)),
                    art = c.result?.photoArt?.toPacked(),
                )
            }
            _ui.update { it.copy(progress = null, slots = slots, nothingFound = slots.none { s -> s.printing != null }) }
        }
    }

    fun newPage() = _ui.update { it.copy(slots = emptyList(), nothingFound = false) }

    suspend fun editionOptions(slot: PageSlot): List<PrintingOption> =
        slot.printing?.let { printingOptions(app.catalog.await(), it.name, slot.art) } ?: emptyList()

    /** Otra edición para una carta de la página; queda como segura. */
    fun changeEdition(slot: PageSlot, p: CardPrinting) = updateSlot(slot) { it.copy(printing = p, exact = true) }

    fun confirm(slot: PageSlot) = updateSlot(slot) { it.copy(exact = true) }

    fun setLanguage(slot: PageSlot, lang: String) = updateSlot(slot) { it.copy(lang = lang) }

    fun toggleSelected(slot: PageSlot) = updateSlot(slot) { it.copy(selected = !it.selected) }

    fun clearSelection() = _ui.update { ui -> ui.copy(slots = ui.slots.map { it.copy(selected = false) }) }

    private fun updateSlot(slot: PageSlot, change: (PageSlot) -> PageSlot) =
        _ui.update { ui -> ui.copy(slots = ui.slots.map { if (it.index == slot.index) change(it) else it }) }

    /**
     * Añade a la colección las cartas reconocidas que aún no se añadieron (las dudosas, para
     * revisar), como si se hubieran escaneado: también se restan de la lista de deseos.
     * Devuelve cuántas se añadieron.
     */
    fun addAll(onDone: (Int) -> Unit) {
        val pending = _ui.value.slots.filter { it.printing != null && !it.added }
        if (pending.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val condition = settings.defaultCondition.value
            for (s in pending) {
                val p = s.printing!!
                store.add(p, foil = !p.hasNonfoil, condition = condition, needsReview = !s.exact, lang = s.lang,
                    art = s.art, deckId = settings.scanDeck.value)
                store.fulfillWish(p.name)
            }
            val done = pending.map { it.index }.toSet()
            _ui.update { ui -> ui.copy(slots = ui.slots.map { if (it.index in done) it.copy(added = true) else it }) }
            withContext(Dispatchers.Main) { onDone(pending.size) }
        }
    }
}

/**
 * Qué ofrecer a cambio de cartas por valor de [target]: de tus cartas para cambio, las más
 * caras que quepan sin pasarse más de un 10 %, y si aún falta, la que más acerque al valor.
 * Devuelve (carta, copias).
 */
fun suggestTrade(cards: List<CollectionGroup>, target: Double): List<Pair<CollectionGroup, Int>> {
    if (target <= 0) return emptyList()
    val units = cards.filter { (it.unitPrice ?: 0.0) > 0 }
        .flatMap { g -> List(g.quantity) { g } }
        .sortedByDescending { it.unitPrice }
    val chosen = mutableListOf<CollectionGroup>()
    var sum = 0.0
    for (g in units) {
        val p = g.unitPrice!!
        if (sum + p <= target * 1.1) { chosen += g; sum += p }
        if (sum >= target * 0.95) break
    }
    if (sum < target * 0.95) {
        val rest = units.toMutableList().apply { chosen.forEach { remove(it) } }
        rest.minByOrNull { kotlin.math.abs(target - (sum + it.unitPrice!!)) }
            ?.takeIf { kotlin.math.abs(target - (sum + it.unitPrice!!)) < target - sum }
            ?.let { chosen += it }
    }
    return chosen.groupBy { it }.map { (g, list) -> g to list.size }
}
