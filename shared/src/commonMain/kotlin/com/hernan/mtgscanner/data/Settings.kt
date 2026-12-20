package com.hernan.mtgscanner.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Preferencias del usuario. El estado por defecto es NM. */
class Settings(private val prefs: Prefs = platformPrefs("settings")) {

    private val _currency = MutableStateFlow(
        runCatching { Currency.valueOf(prefs.getString("currency", null)!!) }.getOrElse { defaultCurrency(deviceRegion()) }
    )
    val currency: StateFlow<Currency> = _currency

    private val _defaultCondition = MutableStateFlow(prefs.getString("condition", "NM")!!)
    val defaultCondition: StateFlow<String> = _defaultCondition

    /** Mazo al que van las cartas escaneadas; null = ninguno. */
    private val _scanDeck = MutableStateFlow(prefs.getLong("scan_deck", 0L).takeIf { it > 0 })
    val scanDeck: StateFlow<Long?> = _scanDeck

    fun setScanDeck(id: Long?) {
        prefs.edit().putLong("scan_deck", id ?: 0L).apply()
        _scanDeck.value = id
    }

    private val _priceKind = MutableStateFlow(
        runCatching { PriceKind.valueOf(prefs.getString("price_kind", null)!!) }.getOrDefault(PriceKind.TREND)
    )
    val priceKind: StateFlow<PriceKind> = _priceKind

    fun setPriceKind(k: PriceKind) {
        prefs.edit().putString("price_kind", k.name).apply()
        _priceKind.value = k
    }

    /** Idioma de la app elegido en ella ("en", "es"...); null = el del móvil. */
    private val _appLanguage = MutableStateFlow(prefs.getString("app_language", null))
    val appLanguage: StateFlow<String?> = _appLanguage

    fun setAppLanguage(lang: String?) {
        prefs.edit().putString("app_language", lang).apply()
        _appLanguage.value = lang
    }

    /**
     * Funciones en pruebas (páginas de carpeta): ocultas hasta que se activan tocando 7 veces
     * el título de Ajustes. Así las prueban los testers sin que lleguen a todo el mundo.
     */
    private val _labs = MutableStateFlow(prefs.getBoolean("labs", false))
    val labs: StateFlow<Boolean> = _labs

    fun setLabs(on: Boolean) {
        prefs.edit().putBoolean("labs", on).apply()
        _labs.value = on
    }

    /** Modo de prueba: guardar el fotograma de cada carta escaneada ([TestPhotos]). */
    private val _testPhotos = MutableStateFlow(prefs.getBoolean("test_photos", false))
    val testPhotos: StateFlow<Boolean> = _testPhotos

    fun setTestPhotos(on: Boolean) {
        prefs.edit().putBoolean("test_photos", on).apply()
        _testPhotos.value = on
    }

    /** Guardar la foto de cada carta escaneada en su ficha ([CardPhotos]). */
    private val _cardPhotos = MutableStateFlow(prefs.getBoolean("card_photos", false))
    val cardPhotos: StateFlow<Boolean> = _cardPhotos

    fun setCardPhotos(on: Boolean) {
        prefs.edit().putBoolean("card_photos", on).apply()
        _cardPhotos.value = on
    }

    /** Avisar si una carta de la colección sube o baja más de [moverThreshold] % en una semana. */
    private val _moverAlerts = MutableStateFlow(prefs.getBoolean("mover_alerts", false))
    val moverAlerts: StateFlow<Boolean> = _moverAlerts

    private val _moverThreshold = MutableStateFlow(prefs.getLong("mover_threshold", 20L).toInt())
    val moverThreshold: StateFlow<Int> = _moverThreshold

    fun setMoverAlerts(on: Boolean) {
        prefs.edit().putBoolean("mover_alerts", on).apply()
        _moverAlerts.value = on
    }

    fun setMoverThreshold(percent: Int) {
        prefs.edit().putLong("mover_threshold", percent.toLong()).apply()
        _moverThreshold.value = percent
    }

    /** Valorar cada carta según su estado ([conditionFactors]). */
    private val _conditionPricing = MutableStateFlow(prefs.getBoolean("condition_pricing", false))
    val conditionPricing: StateFlow<Boolean> = _conditionPricing

    /** Estado -> porcentaje del precio (ver [DEFAULT_CONDITION_FACTORS]). */
    private val _conditionFactors = MutableStateFlow(readFactors())
    val conditionFactors: StateFlow<Map<String, Int>> = _conditionFactors

    fun setConditionPricing(on: Boolean) {
        prefs.edit().putBoolean("condition_pricing", on).apply()
        _conditionPricing.value = on
    }

    fun setConditionFactor(condition: String, percent: Int) {
        saveFactors(_conditionFactors.value + (condition to percent.coerceIn(0, 100)))
    }

    fun resetConditionFactors() = saveFactors(DEFAULT_CONDITION_FACTORS)

    private fun saveFactors(f: Map<String, Int>) {
        prefs.edit().putString("condition_factors", f.entries.joinToString(",") { "${it.key}=${it.value}" }).apply()
        _conditionFactors.value = f
    }

    /** "EX=85,GD=70,..." Lo que falte, el valor por defecto. */
    private fun readFactors(): Map<String, Int> {
        val saved = prefs.getString("condition_factors", null)?.split(",")?.mapNotNull { part ->
            part.split("=").takeIf { it.size == 2 }?.let { (k, v) -> v.toIntOrNull()?.let { k to it } }
        }?.toMap().orEmpty()
        return DEFAULT_CONDITION_FACTORS.mapValues { (k, v) -> saved[k] ?: v }
    }

    fun setCurrency(c: Currency) {
        prefs.edit().putString("currency", c.name).apply()
        _currency.value = c
    }

    fun setDefaultCondition(c: String) {
        prefs.edit().putString("condition", c).apply()
        _defaultCondition.value = c
    }

    companion object {
        /** Países donde se usa Cardmarket (Europa): euros. En el resto, dólares de TCGplayer. */
        private val EUROPE = setOf(
            "AD", "AL", "AT", "BA", "BE", "BG", "CH", "CY", "CZ", "DE", "DK", "EE", "ES", "FI", "FO", "FR",
            "GB", "GI", "GR", "HR", "HU", "IE", "IS", "IT", "LI", "LT", "LU", "LV", "MC", "MD", "ME", "MK",
            "MT", "NL", "NO", "PL", "PT", "RO", "RS", "SE", "SI", "SK", "SM", "UA", "VA", "XK",
        )

        /** Moneda inicial según el país del móvil (si no se sabe, euros). */
        fun defaultCurrency(region: String?): Currency =
            if (region == null || region.uppercase() in EUROPE) Currency.EUR else Currency.USD
    }
}
