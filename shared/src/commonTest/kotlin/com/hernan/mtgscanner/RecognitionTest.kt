package com.hernan.mtgscanner

import com.hernan.mtgscanner.data.CollectionGroup
import com.hernan.mtgscanner.data.CardPrinting
import com.hernan.mtgscanner.data.NameMatcher
import com.hernan.mtgscanner.data.Prices
import com.hernan.mtgscanner.scan.CollectorInfo
import com.hernan.mtgscanner.scan.FrameRecognizer
import com.hernan.mtgscanner.scan.FrameResult
import com.hernan.mtgscanner.scan.OcrLine
import com.hernan.mtgscanner.scan.ScanSession
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

private fun card(
    name: String, set: String, number: String, released: String,
    promo: Boolean = false, eur: Double = 1.0, setSize: Int? = 250, setType: String = "expansion",
    lang: String = "en",
) = CardPrinting(
    id = "$set-$number", name = name, setCode = set, setName = set.uppercase(), setType = setType,
    setSize = setSize, collectorNumber = number, numberNorm = number.trimStart('0'), rarity = "c",
    releasedAt = released, finishes = 3, promo = promo, lang = lang, prices = Prices(eur, eur * 2, eur, eur * 2),
)

private val BOLTS = listOf( // ordenadas por fecha desc, como las devuelve el catálogo
    card("Lightning Bolt", "sld", "999", "2025-01-01", eur = 5.0, setType = "box"),
    card("Lightning Bolt", "clu", "141", "2024-02-23", eur = 0.5),
    card("Lightning Bolt", "2x2", "117", "2022-07-08", eur = 1.0, setSize = 332),
    card("Lightning Bolt", "m11", "149", "2010-07-16", eur = 1.2, setSize = 249),
    card("Lightning Bolt", "m10", "146", "2009-07-17", eur = 1.5, setSize = 249),
    card("Lightning Bolt", "lea", "161", "1993-08-05", eur = 400.0, setSize = null),
    card("Lightning Bolt", "leb", "162", "1993-10-04", eur = 250.0, setSize = null),
)
private val SHOCK = listOf(card("Shock", "m20", "163", "2019-07-12"))
private val WASTELAND = listOf(card("Wasteland", "ltc", "376", "2023-06-23"), card("Wasteland", "tmp", "330", "1997-10-14"))
private val WASTE_LAND = listOf(card("Waste Land", "cmb2", "121", "2021-01-01"))

private val SWAMPS = listOf(
    card("Swamp", "phuk", "58", "2006-01-01", setSize = 60, eur = 0.2),
    card("Swamp", "psal", "A58", "2005-01-01", setSize = 600, eur = 0.3, lang = "es"),
    card("Swamp", "psal", "F36", "2005-01-01", setSize = 600, eur = 0.3, lang = "es"),
    card("Swamp", "m20", "276", "2019-07-12", setSize = 280, eur = 0.1),
)
private val DARK_RITUALS = listOf(
    card("Dark Ritual", "5ed", "153", "1997-03-24", eur = 2.5),
    card("Dark Ritual", "4bb", "129", "1995-04-01", eur = 12.0, lang = "de"),
)

private val PRINTINGS = mapOf(
    "Swamp" to SWAMPS, "Dark Ritual" to DARK_RITUALS,
    "Lightning Bolt" to BOLTS, "Shock" to SHOCK, "Wasteland" to WASTELAND, "Waste Land" to WASTE_LAND,
)
private val SETS = setOf("phuk", "psal", "5ed", "4bb", "sld", "clu", "2x2", "m11", "m10", "lea", "leb", "m20", "one", "ltc", "tmp", "cmb2", "inr")

private val MATCHER = NameMatcher(listOf(
    "lightningbolt" to "Lightning Bolt", "shock" to "Shock", "firebolt" to "Firebolt",
    "fling" to "Fling", "deliver" to "Stand // Deliver", "delverofsecrets" to "Delver of Secrets",
    "wasteland" to "Wasteland", "wasteland" to "Waste Land", "vodalianmystic" to "Vodalian Mystic",
    "swamp" to "Swamp", "pantano" to "Swamp", "ritualsiniestro" to "Dark Ritual",
))

private fun line(text: String, top: Int, left: Int = 10, right: Int = left + 200) = OcrLine(text, left, top, right, top + 20)

class NameMatcherTest {
    @Test fun exactMatch() = assertEquals(listOf("Lightning Bolt"), MATCHER.match("Lightning Bolt")!!.names)

    /** La distancia por banda y con filas reutilizadas da lo mismo que la tabla entera. */
    @Test fun bandedLevenshteinMatchesTheFullOne() {
        fun full(a: String, b: String): Int {
            val d = Array(a.length + 1) { i -> IntArray(b.length + 1) { j -> if (i == 0) j else if (j == 0) i else 0 } }
            for (i in 1..a.length) for (j in 1..b.length) {
                d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            return d[a.length][b.length]
        }
        val rnd = kotlin.random.Random(7)
        val rowA = IntArray(40)
        val rowB = IntArray(40)
        repeat(5000) {
            val a = String(CharArray(rnd.nextInt(0, 14)) { "abcde"[rnd.nextInt(5)] })
            val b = String(CharArray(rnd.nextInt(0, 14)) { "abcde"[rnd.nextInt(5)] })
            val max = rnd.nextInt(0, 6)
            val expected = full(a, b).let { if (it > max) max + 1 else it }
            assertEquals(expected, NameMatcher.boundedLevenshtein(a, b, max), "$a / $b / $max")
            assertEquals(expected, NameMatcher.boundedLevenshtein(a, b, max, rowA, rowB), "$a / $b / $max (filas reutilizadas)")
        }
    }

    @Test fun toleratesOcrErrors() {
        val m = MATCHER.match("Lightnlng Bo1t")!!
        assertEquals(listOf("Lightning Bolt"), m.names)
        assertEquals(2, m.distance)
    }

    @Test fun ignoresManaSymbolsReadAsLetters() =
        assertEquals(listOf("Lightning Bolt"), MATCHER.matchWords(listOf("Lightning", "Bolt", "R"))!!.names)

    @Test fun prefersFullLineOverShortPrefix() =
        assertEquals(listOf("Delver of Secrets"), MATCHER.matchWords("Delver of Sccrcts".split(" "))!!.names)

    @Test fun keepsAllNamesThatNormalizeTheSame() =
        assertEquals(setOf("Wasteland", "Waste Land"), MATCHER.match("Wasteland")!!.names.toSet())

    @Test fun rejectsUnrelatedText() = assertNull(MATCHER.match("Creature — Goblin"))

    @Test fun shortNamesNeedExactMatch() {
        assertEquals(listOf("Shock"), MATCHER.match("SHOCK")!!.names)
        assertNull(MATCHER.match("Shoek"))
    }

    @Test fun longerNearMatchBeatsShortExactPrefix() {
        val m = NameMatcher(listOf("reclamation" to "Reclamation", "reclamationsage" to "Reclamation Sage"))
        assertEquals(listOf("Reclamation Sage"), m.matchWords("Reclamation Saqe".split(" "))!!.names)
    }

    @Test fun shortNameIsNotTakenFromTheStartOfASentence() {
        val m = NameMatcher(listOf("when" to "Who // What // When // Where // Why"))
        assertNull(m.matchWords("When Venerable Monk comes into".split(" ")))
        assertNotNull(m.matchWords(listOf("When")))
    }

    @Test fun relaxedMatchForBadlyDamagedReadings() {
        assertNull(MATCHER.match("Nodalian Viystio"))
        assertEquals(listOf("Vodalian Mystic"), MATCHER.matchRelaxed("Nodalian Viystio")!!.names)
    }
}

class CollectorParsingTest {
    private fun parse(vararg lines: String) =
        FrameRecognizer.parseCollector(lines.mapIndexed { i, t -> line(t, 900 + i * 20) }, SETS)

    @Test fun oldFormatWithTotal() {
        val info = parse("163/280 C", "M20 • EN")
        assertEquals("m20", info.setCode)
        assertEquals("163", info.number)
        assertEquals(listOf(280), info.setSizes)
    }

    @Test fun newFormatZeroPadded() {
        val info = parse("C 0141", "CLU • EN Artist Name")
        assertEquals("clu", info.setCode)
        assertEquals("141", info.number)
    }

    @Test fun rarityGluedToNumberAndLanguageGluedToSet() {
        val info = parse("RO219", "INRENK DESCHAPS")
        assertEquals("inr", info.setCode)
        assertEquals("219", info.number)
    }

    @Test fun powerToughnessIsNotACollectorNumber() {
        val info = parse("3/3")
        assertNull(info.number)
        assertTrue(info.setSizes.isEmpty())
    }

    @Test fun fixesOcrLetterDigitConfusion() {
        val info = parse("C O141", "M2O • EN")
        assertEquals("m20", info.setCode)
        assertEquals("141", info.number)
    }

    @Test fun uppercaseWordInRulesTextIsNotAStrongSet() {
        val info = parse("Draw a card. Then discard ONE card at random.")
        assertNull(info.setCode)
    }

    @Test fun readsCopyrightYear() = assertEquals(2001, parse("TM &© 1993-2001 Wizards of the Coast, Inc. 53/350").year)
}

class FrameRecognizerTest {
    private val recognizer = FrameRecognizer(MATCHER, SETS, printingsOf = { PRINTINGS[it].orEmpty() })

    @Test fun exactPrintingFromCollectorLine() {
        val r = recognizer.recognize(listOf(
            line("Lightning Bolt", 50), line("Instant", 500), line("117/332 U", 900), line("2X2 • EN", 920),
        ))!!
        assertEquals("2x2-117", r.printing.id)
        assertTrue(r.exact)
    }

    @Test fun singlePrintingIsExact() {
        val r = recognizer.recognize(listOf(line("Shock", 50), line("Instant", 500)))!!
        assertTrue(r.exact)
    }

    @Test fun ambiguousPicksCheapestRegularPrintingAndNeedsReview() {
        val r = recognizer.recognize(listOf(line("Lightning Bolt", 50), line("Instant", 500)))!!
        assertEquals("clu-141", r.printing.id) // no la de Secret Lair, aunque sea más reciente
        assertFalse(r.exact)
    }

    @Test fun copyrightYearNarrowsOldCards() {
        val r = recognizer.recognize(listOf(line("Lightning Bolt", 50), line("Instant", 500), line("© 1993 Wizards", 900)))!!
        assertEquals("leb-162", r.printing.id)
        assertFalse(r.exact)
    }

    @Test fun numberPlusSetSizeIdentifiesPrintingWithoutSetCode() {
        val r = recognizer.recognize(listOf(line("Lightning Bolt", 50), line("Instant", 500), line("Illus. Someone 149/249", 900)))!!
        assertEquals("m11-149", r.printing.id)
        assertTrue(r.exact)
    }

    @Test fun collidingNamesResolvedByCollectorLine() {
        val r = recognizer.recognize(listOf(line("Wasteland", 50), line("Land", 500), line("MO376", 900), line("LTC • EN", 920)))!!
        assertEquals("ltc-376", r.printing.id)
        assertTrue(r.exact)
    }

    @Test fun keywordBelowTypeLineIsNotTakenAsName() =
        assertNull(recognizer.recognize(listOf(line("Creature", 50), line("Fling", 100))))

    @Test fun letterVariantsWithSamePrintedNumberNeedReview() {
        val plains = listOf(card("Plains", "bfz", "254", "2015-10-02"), card("Plains", "bfz", "254a", "2015-10-02"))
        val r = FrameRecognizer.resolve(plains, CollectorInfo(sets = listOf("bfz"), numbers = listOf("254")))
        assertEquals("bfz-254", r.first.id)
        assertFalse(r.second)
    }

    @Test fun copyrightYearContradictingNumberAndSizeIsNotCertain() {
        // "90/383" casa con Ice Age (1995), pero el copyright dice 2006: es la reimpresión.
        val portents = listOf(
            card("Portent", "cst", "90", "2006-07-21", setSize = 62),
            card("Portent", "ice", "90", "1995-06-03", setSize = 383),
        )
        val r = FrameRecognizer.resolve(portents, CollectorInfo(numbers = listOf("90"), setSizes = listOf(383), year = 2006))
        assertEquals("cst-90", r.first.id)
        assertFalse(r.second)
    }

    @Test fun setCodeWithOneWrongLetterAmongTheCardsEditions() {
        val shatters = listOf(
            card("Shatter", "ktk", "120", "2014-09-26", setSize = 269),
            card("Shatter", "dkm", "20", "2006-12-01", setSize = 26),
        )
        val info = FrameRecognizer.parseCollector(listOf(line("20/26s", 900), line("KTN EN", 920)), SETS)
        val r = FrameRecognizer.resolve(shatters, info)
        assertEquals("ktk-120", r.first.id)
    }

    @Test fun ambiguousSetCorrectionIsIgnored() {
        val putrefies = listOf(
            card("Putrefy", "eoc", "124", "2025-08-01"),
            card("Putrefy", "tdc", "300", "2025-04-11"),
        )
        val info = FrameRecognizer.parseCollector(listOf(line("TOCEN GNE CEARLY", 920)), SETS)
        assertFalse(FrameRecognizer.resolve(putrefies, info).second)
    }

    @Test fun setWithoutNumberResolvesWhenUniqueInSet() {
        val r = FrameRecognizer.resolve(BOLTS, CollectorInfo(sets = listOf("m11")))
        assertEquals("m11-149", r.first.id)
        assertTrue(r.second)
    }

    @Test fun spanishNameTranslatesToEnglishCard() {
        val r = recognizer.recognize(listOf(line("Ritual siniestro", 50), line("Interrupción", 500)))!!
        assertEquals("Dark Ritual", r.name)
    }

    @Test fun languageFromSpanishName() =
        assertEquals("es", recognizer.recognize(listOf(line("Ritual siniestro", 50), line("Interrupción", 500)))!!.lang)

    @Test fun languageFromPrintedCodeWinsOverName() {
        // Nombre igual en ambos idiomas ("Shock"), pero la línea de abajo dice ES.
        val r = recognizer.recognize(listOf(line("Shock", 50), line("Instantáneo", 500), line("163/280 C", 900), line("M20 • ES", 920)))!!
        assertEquals("es", r.lang)
        assertEquals("m20-163", r.printing.id)
    }

    @Test fun englishCardIsEnglish() {
        val r = recognizer.recognize(listOf(line("Shock", 50), line("Instant", 500), line("163/280 C", 900), line("M20 • EN", 920)))!!
        assertEquals("en", r.lang)
    }

    @Test fun otherPrintedLanguageCodes() {
        fun lang(code: String) = FrameRecognizer.parseCollector(listOf(line("R 0163", 900), line("M20 • $code ARTIST", 920)), SETS).language
        assertEquals(listOf("fr", "de", "it", "pt"), listOf("FR", "DE", "IT", "PT").map(::lang))
        assertEquals("fr", FrameRecognizer.parseCollector(listOf(line("R 0163", 900), line("M20FR ARTIST", 920)), SETS).language)
        val r = recognizer.recognize(listOf(line("Shock", 50), line("Éphémère", 500), line("163/280 C", 900), line("M20 • FR", 920)))!!
        assertEquals("fr", r.lang)
        assertEquals("m20-163", r.printing.id)
    }

    /** Sin código de idioma, la línea de tipo en un idioma concreto lo decide. */
    @Test fun languageFromTypeLine() {
        assertEquals("de", recognizer.recognize(listOf(line("Shock", 50), line("Spontanzauber", 500)))!!.lang)
        assertEquals("it", recognizer.recognize(listOf(line("Shock", 50), line("Istantaneo", 500)))!!.lang)
        assertEquals("pt", recognizer.recognize(listOf(line("Shock", 50), line("Mágica Instantânea", 500)))!!.lang)
        // "Creature" / "Créature": no distingue inglés de francés; sin más pistas, inglés.
        assertEquals("en", recognizer.recognize(listOf(line("Shock", 50), line("Créature", 500)))!!.lang)
    }

    /** Las palabras de tipo largas se reconocen con errores de lectura, salvo si se parecen más a una inglesa. */
    @Test fun misreadLongTypeWords() {
        assertEquals("de", recognizer.recognize(listOf(line("Shock", 50), line("Beschyürung yon Goblin", 500)))!!.lang)
        assertEquals("fr", recognizer.recognize(listOf(line("Shock", 50), line("Enchantenent", 500)))!!.lang)
        assertEquals("en", recognizer.recognize(listOf(line("Shock", 50), line("Enchantmemt", 500)))!!.lang)
    }

    // ---- Errores vistos en fotos reales del móvil

    /** Sin leer el nombre ni el tipo antiguo, "Retira del juego..." no es "Retirar" (Withdraw en portugués). */
    @Test fun rulesSentenceIsNotAName() {
        val r = FrameRecognizer(
            NameMatcher(listOf("shock" to "Shock", "retirar" to "Withdraw")), SETS, printingsOf = { PRINTINGS[it].orEmpty() },
            nameLanguages = { if (it == "retirar") listOf("pt") else null },
        )
        assertNull(r.recognize(listOf(
            line("Cbpdho cn yuadhuno", 50), line("Heclizo instunuteo", 480), line("Retira del juego la criatura objetivo.", 520),
        )))
        assertNull(r.recognize(listOf(line("Hechizo instantáneo", 480), line("Retira del juego la criatura objetivo.", 520))))
    }

    /** "Montafña" se parece a "Montagna" (italiano), pero la línea de tipo es española. */
    @Test fun misreadForeignNameTakesTheTypeLineLanguage() {
        val r = FrameRecognizer(
            NameMatcher(listOf("mountain" to "Mountain", "montana" to "Mountain", "montagna" to "Mountain")), SETS,
            printingsOf = { PRINTINGS["Shock"].orEmpty() },
            nameLanguages = { mapOf("montana" to listOf("es"), "montagna" to listOf("it"))[it] },
        )
        assertEquals("es", r.recognize(listOf(line("Montafña", 50), line("Tierra básica - Montaña", 500)))!!.lang)
        assertEquals("it", r.recognize(listOf(line("Montagna", 50), line("Terra Base - Montagna", 500)))!!.lang)
    }

    /**
     * Un nombre que es igual en portugués y en español, con la línea de tipo mal leída
     * ("Iyocar"): decide el texto de reglas. Y un nombre igual que en inglés, también.
     */
    @Test fun languageFromRulesTextWhenNameAndTypeDoNotDecide() {
        val r = FrameRecognizer(
            NameMatcher(listOf("alquimistasamita" to "Samite Alchemist", "alibaba" to "Ali Baba")), SETS,
            printingsOf = { PRINTINGS["Shock"].orEmpty() },
            nameLanguages = { mapOf("alquimistasamita" to listOf("pt", "es"))[it] },
        )
        val spanish = listOf(
            line("Aleuinnista Samir", 50), line("Iyocar alqrurirriista", 500),
            line("Previene hasta 4 puntos de", 540), line("dano a una criatura que tu contro-", 570),
            line("las. Gira esa criatura. La criatura", 600), line("no se endereza durante tu próxima", 630),
        )
        assertEquals("es", r.recognize(spanish)!!.lang)
        val aliBaba = listOf(
            line("Ali Baba", 50), line("Invoear Ali Baba", 500),
            line("Gira el muro objetivo.", 540), line("«Cuando llegó a la entrada de la", 570),
            line("caverna, pronunció las palabras", 600), line("mágicas: ¡Ábrete, Sésamo!» Las Mil y Una Noches", 630),
        )
        assertEquals("es", r.recognize(aliBaba)!!.lang)
        val english = listOf(
            line("Ali Baba", 50), line("Summon Ali Baba", 500),
            line("Tap target wall.", 540), line("Until end of turn, the player", 570),
        )
        assertEquals("en", r.recognize(english)!!.lang)
    }

    /**
     * El nombre partido en dos líneas no es su última palabra ("pantano" sola es Swamp); y el
     * nombre de otra carta asomando por encima no tapa el de esta, exacto sobre su línea de tipo.
     */
    @Test fun nameOverTwoLinesAndNeighbourCardAbove() {
        val r = FrameRecognizer(
            NameMatcher(listOf(
                "viboradepantano" to "Marsh Viper", "pantano" to "Swamp",
                "alibaba" to "Ali Baba", "comercianteenano" to "Dwarven Trader",
            )), SETS,
            printingsOf = { listOf(card(it, "4ed", "1", "1995-04-01", eur = 0.1, setSize = null)) },
        )
        val viper = listOf(
            line("Víbora de", 50), line("pantano", 80), line("Invocar vibora", 500),
            line("Si la Vibora de pantano daña al oponente, éste", 540),
        )
        assertEquals("Marsh Viper", r.recognize(viper)!!.name)
        val trader = listOf(
            line("Hlí Babá", 20), line("Comerciante enano", 60), line("Invocar enano", 500),
            line("«No venderian a sus familias...", 540),
        )
        assertEquals("Dwarven Trader", r.recognize(trader)!!.name)
    }

    /** Título ilegible, pero la carta se nombra en su texto: "Fireblast deals 4 damage". */
    @Test fun nameFoundInRulesText() {
        val r = FrameRecognizer(
            NameMatcher(listOf("fireblast" to "Fireblast", "firebolt" to "Firebolt", "tarmogoyf" to "Tarmogoyf")), SETS,
            printingsOf = { listOf(card(it, "vis", "79", "1997-02-03", eur = 1.0, setSize = null)) },
        )
        val lines = listOf(
            line("taveblazt", 50), line("Instant", 500),
            line("You may sacrifice two mountains instead", 540),
            line("of paying Fireblast's casting cost.", 570),
            line("Fireblast deals 4 damage to target", 600),
        )
        assertEquals("Fireblast", r.recognize(lines)!!.name)
        // Sin el nombre en el texto, no se inventa nada.
        assertNull(r.recognize(lines.take(3)))
    }

    /** Revised lleva "Illus. ©" y ninguna línea de Wizards; 4ª edición, "© 1995 Wizards of the Coast". */
    @Test fun revisedAndFourthEditionByTheirFooter() {
        val drain = listOf(
            card("Drain Life", "4ed", "132", "1995-04-01", eur = 0.3, setSize = null),
            card("Drain Life", "3ed", "106", "1994-04-11", eur = 0.8, setSize = null),
        )
        fun pick(vararg footer: String) =
            FrameRecognizer.resolve(drain, FrameRecognizer.parseCollector(footer.mapIndexed { i, t -> line(t, 900 + 20 * i) }, SETS)).first.setCode
        assertEquals("3ed", pick("toughness.", "IIus. ODouglas Shuler"))
        assertEquals("3ed", pick("Iis, �-Ron Spencer"))
        assertEquals("3ed", pick("IIfus. OrAnson Maddocks"))
        assertEquals("4ed", pick("Illus. Omaha Perez")) // un ilustrador que empieza por O no es el ©
        assertEquals("4ed", pick("Illus. Douglas Shuler", "1995 Wzrds of the Coastr Idg Todos loderechos"))
        assertEquals("4ed", pick("Illus. Douglas Shuler")) // sin pistas: la más barata
    }

    /** Con borde blanco en la foto, Revised; sin él, Beta (borde negro). Ninguna se da por segura. */
    @Test fun borderColorPicksTheEdition() {
        val drain = listOf(
            card("Drain Life", "leb", "108", "1993-10-04", eur = 90.0, setSize = null).copy(border = 'b'),
            card("Drain Life", "3ed", "106", "1994-04-11", eur = 0.8, setSize = null).copy(border = 'w'),
        )
        val r = FrameRecognizer(NameMatcher(listOf("drainlife" to "Drain Life")), SETS, printingsOf = { drain })
        val lines = listOf(
            line("Drain Life", 50, left = 110, right = 300), line("Sorcery", 500, left = 110, right = 260),
            line("Drain Life does 1 damage to a single target", 540, left = 110, right = 500),
            line("for each swamp in play. You may not", 570, left = 110, right = 490),
        )
        // Mesa oscura; franja blanca (el borde) justo fuera del marco; marco gris.
        fun sampler(white: Boolean) = com.hernan.mtgscanner.scan.ArtSampler { x, _ ->
            when {
                x < 62 -> 0x5A3C28
                x < 81 -> if (white) 0xF0F0F0 else 0x202020
                else -> 0x787878
            }
        }
        val revised = r.recognize(lines, sampler(white = true))!!
        assertEquals("3ed", revised.printing.setCode)
        assertFalse(revised.exact)
        assertEquals("leb", r.recognize(lines, sampler(white = false))!!.printing.setCode)

        // Mantel de cuadros claro (no es borde blanco: no es liso) y borde negro.
        val tablecloth = com.hernan.mtgscanner.scan.ArtSampler { x, _ ->
            when {
                x < 62 -> if ((x / 3) % 2 == 0) 0xE8E4E0 else 0xC84040
                x < 81 -> 0x262626
                else -> 0x787878
            }
        }
        assertEquals("leb", r.recognize(lines, tablecloth)!!.printing.setCode)
        // Poca luz: el borde blanco se ve gris (no llega a blanco), pero más claro que la mesa y el marco.
        val dim = com.hernan.mtgscanner.scan.ArtSampler { x, _ ->
            when {
                x < 62 -> 0x50463C
                x < 81 -> 0x8C8C8C
                else -> 0x464646
            }
        }
        assertEquals("3ed", r.recognize(lines, dim)!!.printing.setCode)
    }

    /** "Braingeyser" es la carta de Beta, no la cara de "Dirgur Focusmage // Braingeyser". */
    @Test fun wholeCardBeatsAFaceWithTheSameName() {
        val beta = card("Braingeyser", "leb", "50", "1993-10-04", eur = 80.0, setSize = null)
        val soc = card("Dirgur Focusmage // Braingeyser", "soc", "68", "2025-01-01", eur = 0.3)
        val r = FrameRecognizer(
            NameMatcher(listOf("braingeyser" to "Braingeyser", "braingeyser" to "Dirgur Focusmage // Braingeyser")), SETS,
            printingsOf = { if (it == "Braingeyser") listOf(beta) else listOf(soc) },
        )
        assertEquals("Braingeyser", r.recognize(listOf(line("Braingeyser", 50), line("Sorcery", 500)))!!.name)

        // Con las dos caras iguales ("X // X", Secret Lair) también es la carta entera.
        val sld = card("Anointed Procession // Anointed Procession", "sld", "1511", "2023-01-01", eur = 0.2)
        val akh = card("Anointed Procession", "akh", "2", "2017-04-28", eur = 3.0)
        val r2 = FrameRecognizer(
            NameMatcher(listOf("anointedprocession" to "Anointed Procession", "anointedprocession" to sld.name)), SETS,
            printingsOf = { if (it == sld.name) listOf(sld) else listOf(akh) },
        )
        assertEquals(sld.name, r2.recognize(listOf(line("Anointed Procession", 50), line("Enchantment", 500)))!!.name)
    }

    /** "Tsla" sobre "Tierra" es "Isla": las básicas admiten un error aunque el nombre sea corto. */
    @Test fun misreadBasicLandOverALandTypeLine() {
        val r = FrameRecognizer(
            NameMatcher(listOf("island" to "Island", "isla" to "Island", "tesla" to "Tesla")), SETS,
            printingsOf = { name -> listOf(card(name, "4ed", "367", "1995-04-01")) },
            nameLanguages = { if (it == "isla") listOf("es") else null },
        )
        val island = r.recognize(listOf(line("Tsla", 50), line("Tierra", 500), line("Añade a tu reserva de maná.", 540)))!!
        assertEquals("Island", island.name)
        assertEquals("es", island.lang)
        // Sin línea de tipo de tierra no se arriesga.
        assertNull(r.recognize(listOf(line("Tsla", 50), line("Criatura", 500), line("Vuela.", 540))))
    }

    /** "Tierra" bajo un nombre mal leído es la línea de tipo, no la cara "Earth" de Heaven // Earth. */
    @Test fun typeLineMatchingAFaceIsNotTheName() {
        val r = FrameRecognizer(
            NameMatcher(listOf("isla" to "Island", "tierra" to "Heaven // Earth")), SETS,
            printingsOf = { name -> listOf(card(name, "4ed", "367", "1995-04-01")) },
            nameLanguages = { if (it == "tierra" || it == "isla") listOf("es") else null },
        )
        assertEquals("Island", r.recognize(listOf(line("Isia", 50), line("Tierra", 500), line("Añade a tu reserva de maná.", 540)))!!.name)
        assertNull(r.recognize(listOf(line("Xyzw", 50), line("Tierra", 500), line("Añade a tu reserva de maná.", 540))))
    }

    /** "Apatía" se escribe igual en portugués, pero "Encantar criatura" es español. */
    @Test fun typeLineOfOneLanguageBeatsTheNameAlias() {
        val r = FrameRecognizer(
            NameMatcher(listOf("apathy" to "Apathy", "apatia" to "Apathy")), SETS,
            printingsOf = { listOf(card("Apathy", "wth", "33", "1997-06-09")) },
            nameLanguages = { if (it == "apatia") listOf("pt") else null },
        )
        assertEquals("es", r.recognize(listOf(line("Apatía", 50), line("Encantar criatura", 500)))!!.lang)
        // Con "Criatura" (español o portugués) decide el nombre: portugués.
        assertEquals("pt", r.recognize(listOf(line("Apatía", 50), line("Criatura - Humano", 500)))!!.lang)
    }

    /** "Invocar zombi" o "Encantar criatura" como tipo: la carta es antigua, no de 10ª edición. */
    @Test fun oldTypeWordingLimitsTheYear() {
        val fear = listOf(
            card("Fear", "10e", "142", "2007-07-13", eur = 0.1),
            card("Fear", "4ed", "137", "1995-04-01", eur = 0.3, setSize = null),
        )
        val r = FrameRecognizer(NameMatcher(listOf("fear" to "Fear")), SETS, printingsOf = { fear })
        assertEquals("4ed", r.recognize(listOf(line("Fear", 50), line("Enchant Creature", 500)))!!.printing.setCode)
        assertEquals("10e", r.recognize(listOf(line("Fear", 50), line("Enchantment - Aura", 500)))!!.printing.setCode)
    }

    /** Un mazo de iniciación (Introductory Two-Player) no gana por ser el más barato. */
    @Test fun starterDecksAreNotTheDefault() {
        val potion = listOf(
            card("Alabaster Potion", "itp", "1", "1996-12-31", eur = 0.1, setType = "starter"),
            card("Alabaster Potion", "4ed", "4", "1995-04-01", eur = 0.2, setSize = null),
        )
        assertEquals("4ed", FrameRecognizer.defaultPick(potion).setCode)
    }

    /** Una habilidad sola en su línea ("Flying") no es un nombre ("Fling"). */
    @Test fun keywordLineIsNotAName() {
        val r = FrameRecognizer(NameMatcher(listOf("fling" to "Fling", "shock" to "Shock")), SETS, printingsOf = { PRINTINGS["Shock"].orEmpty() })
        assertNull(r.recognize(listOf(line("Berrs Agel", 50), line("3*", 60), line("Flying", 520))))
    }

    /** A igual distancia gana el nombre de la misma longitud: el OCR cambia letras ("Ierror" -> "Terror"). */
    @Test fun ocrSubstitutionPreferredOnTies() =
        assertEquals(listOf("Terror"), NameMatcher(listOf("error" to "Trial // Error", "terror" to "Terror")).match("Ierror")!!.names)

    /** "Criatura" es español o portugués, nunca inglés: con un nombre igual en todos los idiomas, español. */
    @Test fun sharedForeignTypeWordPrefersSpanish() =
        assertEquals("es", recognizer.recognize(listOf(line("Shock", 50), line("Criatura legendaria - Humano", 500)))!!.lang)

    /** El idioma se busca bajo el nombre: "Terra" (italiano "tierra") en el nombre no cuenta. */
    @Test fun nameLineIsNotTheTypeLine() {
        val r = FrameRecognizer(NameMatcher(listOf("terra" to "Terra")), SETS, printingsOf = { PRINTINGS["Shock"].orEmpty() })
        assertEquals("en", r.recognize(listOf(line("Terra", 50), line("Legendary Creature", 500)))!!.lang)
    }

    /** Un nombre leído a medias que se parece a una traducción no vence a "Sorcery". */
    @Test fun englishTypeLineBeatsFuzzyForeignName() {
        val r = FrameRecognizer(
            NameMatcher(listOf("shock" to "Shock", "choque" to "Shock")), SETS, printingsOf = { PRINTINGS[it].orEmpty() },
            nameLanguages = { if (it == "choque") listOf("es") else null },
        )
        assertEquals("en", r.recognize(listOf(line("Choque", 50), line("Sorcery", 500)))!!.lang)
    }

    @Test fun printedLanguageOnlyNextToTheSetCode() {
        // El artista pegado: "RNA EN TITUS LUNTER" -> "ENTITUS" no es italiano.
        assertEquals("en", FrameRecognizer.parseCollector(listOf(line("260/259 L", 900), line("M20 ENTITUS LUNTER", 920)), SETS).language)
        // En texto en mayúsculas, "DE" es una preposición.
        assertEquals(null, FrameRecognizer.parseCollector(listOf(line("CARTA DE M20 BLANCA", 900)), SETS).language)
        assertEquals("de", FrameRecognizer.parseCollector(listOf(line("R 0163", 900), line("M20 • DE >RUWEN LIU", 920)), SETS).language)
    }

    /** Un nombre que se escribe igual en español y portugués: decide la línea de tipo. */
    @Test fun nameSharedBetweenLanguages() {
        val r = FrameRecognizer(
            NameMatcher(listOf("shock" to "Shock", "choque" to "Shock")), SETS, printingsOf = { PRINTINGS[it].orEmpty() },
            nameLanguages = { if (it == "choque") listOf("es", "pt") else null },
        )
        assertEquals("pt", r.recognize(listOf(line("Choque", 50), line("Mágica Instantânea", 500)))!!.lang)
        assertEquals("es", r.recognize(listOf(line("Choque", 50), line("Instantáneo", 500)))!!.lang)
        assertEquals("es", r.recognize(listOf(line("Choque", 50), line("Criatura", 500)))!!.lang) // compartida: el más frecuente
    }

    @Test fun recentCardsPrintSpForSpanish() =
        assertEquals("es", FrameRecognizer.parseCollector(listOf(line("R 0163", 900), line("M20 • SP >RUWEN LIU", 920)), SETS).language)

    @Test fun gluedSpanishCodeIsRead() =
        assertEquals("es", FrameRecognizer.parseCollector(listOf(line("R 0163", 900), line("M20ES ARTIST", 920)), SETS).language)

    @Test fun spanishOnlyEditionPreferredForSpanishCards() {
        // Colección Salvat: la carta dice "58/60", Scryfall la numera "A58".
        val r = recognizer.recognize(listOf(
            line("Pantano", 50), line("Tierra básica Pantano", 500), line("TM & 1993-2005 Wizards 58/60", 900),
        ))!!
        assertEquals("psal-A58", r.printing.id)
        assertTrue(r.exact)
    }

    /** Una carta francesa no puede ser de Salvat 2011 (solo en inglés): es la de Salvat 2005. */
    @Test fun editionsNotPrintedInTheCardLanguageAreDiscarded() {
        val r = FrameRecognizer(
            NameMatcher(listOf("swamp" to "Swamp", "marais" to "Swamp")), SETS, printingsOf = { PRINTINGS[it].orEmpty() },
            nameLanguages = { if (it == "marais") listOf("fr") else null },
            setLanguages = { if (it == "psal") setOf("es", "fr", "it") else emptySet() },
        ).recognize(listOf(
            line("Marais", 50), line("Terrain de base : marais", 500), line("TM & 1993-2006 Wizards 58/60", 900),
        ))!!
        assertEquals("fr", r.lang)
        assertEquals("psal-A58", r.printing.id)
        assertTrue(r.exact)
    }

    @Test fun englishCardDoesNotPreferSpanishOnlyEditions() {
        val r = recognizer.recognize(listOf(
            line("Swamp", 50), line("Basic Land - Swamp", 500), line("TM & 1993-2005 Wizards 58/60", 900),
        ))!!
        assertEquals("phuk-58", r.printing.id)
    }

    @Test fun noCardText() = assertNull(recognizer.recognize(listOf(line("hello world", 50))))

    @Test fun cardWithoutReadableNameIdentifiedByCollectorLine() {
        // Tierra de arte completo: no hay nombre legible, pero sí "R 1946" y "SLD EN".
        val island = card("Island", "sld", "1946", "2025-01-01", setType = "box")
        val r = FrameRecognizer(
            MATCHER, SETS,
            printingsOf = { name -> PRINTINGS[name].orEmpty() },
            bySetAndNumber = { set, num -> island.takeIf { set == "sld" && num == "1946" } },
        ).recognize(listOf(line("AND", 50), line("R 1946", 900), line("SLD EN >ASHLEY DREYRUS", 920)))!!
        assertEquals("sld-1946", r.printing.id)
        assertTrue(r.exact)
    }
}

class ScanSessionTest {
    private fun frame(name: String, exact: Boolean) =
        FrameResult(name, PRINTINGS.getValue(name)[0], exact, CollectorInfo())

    @Test fun exactReadingIsAddedAtOnceThenLocks() {
        val s = ScanSession()
        assertNotNull(s.onFrame(frame("Shock", true), 0))
        // Sigue en cámara: no se vuelve a contar.
        assertNull(s.onFrame(frame("Shock", true), 100))
        assertNull(s.onFrame(frame("Shock", true), 200))
    }

    @Test fun ambiguousNeedsTwoFrames() {
        val s = ScanSession(ambiguousWaitMs = 0)
        assertNull(s.onFrame(frame("Shock", false), 0))
        assertNotNull(s.onFrame(frame("Shock", false), 100))
    }

    @Test fun sameCardAgainAfterRemoving() {
        val s = ScanSession()
        assertNotNull(s.onFrame(frame("Shock", true), 0))
        s.onFrame(null, 1200) // la carta ha salido
        assertNotNull(s.onFrame(frame("Shock", true), 1300))
    }

    @Test fun differentCardIsAddedImmediately() {
        val s = ScanSession()
        s.onFrame(frame("Shock", true), 0)
        assertEquals("Lightning Bolt", s.onFrame(frame("Lightning Bolt", true), 100)!!.name)
    }

    @Test fun ambiguousWaitsForExactReading() {
        val s = ScanSession()
        assertNull(s.onFrame(frame("Lightning Bolt", false), 0))
        assertNull(s.onFrame(frame("Lightning Bolt", false), 100))
        val r = s.onFrame(frame("Lightning Bolt", true), 200)
        assertTrue(r!!.exact)
    }

    @Test fun samePrintingStaysLocked() {
        val s = ScanSession()
        val bolt = FrameResult("Lightning Bolt", BOLTS[2], true, CollectorInfo())
        assertNotNull(s.onFrame(bolt, 0))
        for (t in 100..3000 step 100) assertNull(s.onFrame(bolt, t.toLong()))
    }

    @Test fun otherExactPrintingOfSameNameIsANewCard() {
        // Pantano de una edición y luego pantano de otra, sin retirar la mano: la otra
        // impresión necesita dos fotogramas (un número mal leído un instante no cuenta).
        val s = ScanSession()
        val a = FrameResult("Lightning Bolt", BOLTS[2], true, CollectorInfo())
        val b = FrameResult("Lightning Bolt", BOLTS[3], true, CollectorInfo())
        assertNotNull(s.onFrame(a, 0))
        assertNull(s.onFrame(b, 100))
        assertEquals(BOLTS[3].id, s.onFrame(b, 200)!!.printing.id)
    }

    @Test fun numberMisreadForOneFrameIsNotAnotherCard() {
        val s = ScanSession()
        val a = FrameResult("Lightning Bolt", BOLTS[2], true, CollectorInfo())
        val misread = FrameResult("Lightning Bolt", BOLTS[3], true, CollectorInfo())
        assertNotNull(s.onFrame(a, 0))
        assertNull(s.onFrame(misread, 100)) // un fotograma con el número mal leído
        for (t in 200..1000 step 100) assertNull(s.onFrame(a, t.toLong()))
    }

    @Test fun shortGapBetweenIdenticalCopies() {
        val s = ScanSession()
        assertNotNull(s.onFrame(frame("Shock", true), 0))
        s.onFrame(null, 400)
        s.onFrame(null, 750) // la mano tapa el marco ~0,6 s mientras se cambia la carta
        assertNotNull(s.onFrame(frame("Shock", true), 850))
    }

    @Test fun pendingAmbiguousCardIsAddedWhenNextCardArrives() {
        val s = ScanSession()
        s.onFrame(frame("Lightning Bolt", false), 0)
        assertNull(s.onFrame(frame("Lightning Bolt", false), 200)) // esperando la edición
        val flushed = s.onFrame(frame("Shock", true), 400)          // llega otra carta
        assertEquals("Lightning Bolt", flushed!!.name)
        assertFalse(flushed.exact)
        assertEquals("Shock", s.onFrame(frame("Shock", true), 600)!!.name)
    }

    @Test fun pendingAmbiguousCardIsAddedWhenRemoved() {
        val s = ScanSession()
        s.onFrame(frame("Lightning Bolt", false), 0)
        s.onFrame(frame("Lightning Bolt", false), 200)
        assertNull(s.onFrame(null, 400))
        assertEquals("Lightning Bolt", s.onFrame(null, 600)!!.name)
    }

    @Test fun singleMisreadIsNeverAdded() {
        val s = ScanSession()
        s.onFrame(frame("Shock", false), 0)                 // una sola lectura suelta, dudosa
        assertNull(s.onFrame(frame("Lightning Bolt", false), 200))
        assertNull(s.onFrame(null, 800))
    }

    @Test fun ambiguousIsAddedAfterTimeout() {
        val s = ScanSession()
        s.onFrame(frame("Lightning Bolt", false), 0)
        assertNull(s.onFrame(frame("Lightning Bolt", false), 500))
        val r = s.onFrame(frame("Lightning Bolt", false), 1000)
        assertFalse(r!!.exact)
    }
}

class GuideRegionTest {
    // Móvil vertical: vista 1080×2200, imagen de análisis 1080×1920 (ya girada).
    private val region = com.hernan.mtgscanner.scan.GuideRegion.inImage(1080, 2200, 1080, 1920)

    @Test fun cardInsideGuideIsKept() {
        val name = OcrLine("Shock", 300, 600, 700, 640)
        assertEquals(1, com.hernan.mtgscanner.scan.GuideRegion.filter(listOf(name), region).size)
    }

    @Test fun cardAboveGuideIsIgnored() {
        // Otra carta asomando por arriba del marco: su nombre no debe contar.
        val other = OcrLine("Lightning Bolt", 300, 60, 700, 100)
        assertTrue(com.hernan.mtgscanner.scan.GuideRegion.filter(listOf(other), region).isEmpty())
    }

    @Test fun guideIsCenteredWithCardProportions() {
        val cx = (region.left + region.right) / 2
        val cy = (region.top + region.bottom) / 2
        assertEquals(540f, cx, 1f)
        assertEquals(960f, cy, 1f)
        assertEquals(88f / 63f, (region.bottom - region.top) / (region.right - region.left), 0.01f)
    }
}

class ArtSignatureTest {
    private fun pattern(x: Int, y: Int): Int {
        val r = (x * 7 + y * 3) % 256
        val g = (x * x + y) % 256
        val b = ((x / 10) * (y / 10) * 13) % 256
        return (r shl 16) or (g shl 8) or b
    }

    /** La miniatura de la foto debe parecerse a la que calcula Python para la misma imagen. */
    @Test fun matchesPythonThumbnail() {
        // Python recorta un 4 % por lado antes de reducir (THUMB_INSET).
        val photo = com.hernan.mtgscanner.scan.ArtSignature.compute(8f, 6f, 192f, 144f, ::pattern)
        val hex = "870c81381772c62563684b74775576a16977477978a89369a81993484976b7837988bc7d381783c25486688b7a68c57dc72485677b7a68c586a6488747797aa2c378874c8637977ca8237788ac77382786c7848b672b8563758ba76883486a8a683589a7a882487989a74386876c88345887c8a386784c7938478ac77376699c86578678b85789559a8b98847b983b88495a8b974487985b88388887c8538a758c8a586688b88686785c8d577689b97787588a8498648496ab89389876c9b385996b83376884c95386783c87483686b75686587a83899483b87672579a6688847a979b81377885c78389788c8d467683c9837476cc75476667b7a579584a8888948a985a7a46697e89947697aa7936887bb8837b886c8839a787c9b578674b7c"
        val ref = com.hernan.mtgscanner.scan.ArtSignature.fromPacked(ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() })
        assertTrue(photo.similarity(ref) > 0.9, "similitud ${photo.similarity(ref)}")
    }

    /** Imagen suave (como una ilustración, no ruido): degradados y manchas. */
    private fun smooth(x: Int, y: Int): Int {
        val r = (128 + 100 * kotlin.math.sin(x / 23.0) * kotlin.math.cos(y / 31.0)).toInt()
        val g = (128 + 90 * kotlin.math.sin((x + y) / 40.0)).toInt()
        val b = (128 + 80 * kotlin.math.cos(x / 17.0 - y / 29.0)).toInt()
        return (r shl 16) or (g shl 8) or b
    }

    @Test fun toleratesBrightnessAndSmallShifts() {
        val a = com.hernan.mtgscanner.scan.ArtSignature.compute(0f, 0f, 200f, 150f, ::smooth)
        val darker = com.hernan.mtgscanner.scan.ArtSignature.compute(6f, 4f, 206f, 154f) { x, y ->
            val c = smooth(x, y)
            (((c shr 16) and 0xFF) * 7 / 10 shl 16) or (((c shr 8) and 0xFF) * 7 / 10 shl 8) or ((c and 0xFF) * 7 / 10)
        }
        val other = com.hernan.mtgscanner.scan.ArtSignature.compute(0f, 0f, 200f, 150f) { x, y -> smooth(y * 2 + 50, x / 2) }
        assertTrue(a.similarity(darker) > 0.9, "oscurecida ${a.similarity(darker)}")
        assertTrue(a.similarity(darker) - a.similarity(other) > 0.15, "otra ${a.similarity(other)}")
    }

    /** Luz cálida y reflejo de funda (más rojo, menos azul, menos contraste): sigue siendo la misma ilustración. */
    /** "Mox Derl" no se parece lo bastante a ningún nombre: decide la ilustración entre los parecidos. */
    @Test fun badlyReadNameConfirmedByTheIllustration() {
        val pearlArt = com.hernan.mtgscanner.scan.ArtSignature.compute(0f, 0f, 200f, 150f, ::smooth)
        val jetArt = com.hernan.mtgscanner.scan.ArtSignature.compute(0f, 0f, 200f, 150f) { x, y -> smooth(y * 2 + 50, x / 2) }
        val pearl = card("Mox Pearl", "leb", "264", "1993-10-04", setSize = null).copy(artId = 1)
        val jet = card("Mox Jet", "leb", "263", "1993-10-04", setSize = null).copy(artId = 2)
        val r = FrameRecognizer(
            NameMatcher(listOf("moxpearl" to "Mox Pearl", "moxjet" to "Mox Jet")), SETS,
            printingsOf = { if (it == "Mox Pearl") listOf(pearl) else listOf(jet) },
            artOf = { mapOf(1 to pearlArt, 2 to jetArt)[it] },
        )
        val lines = listOf(
            line("Mox Derl", 50, left = 100, right = 300),
            line("Add 1 white mana", 420, left = 100, right = 500),
            line("to your mana pool. Tapping this", 450, left = 100, right = 480),
        )
        // La zona de la ilustración que estima la app (looseArtRegion) con estas líneas.
        val (l, t, rr, b) = listOf(124f, 98.46f, 476f, 369.23f)
        fun photo(f: (Int, Int) -> Int) = com.hernan.mtgscanner.scan.ArtSampler { x, y ->
            f(((x - l) / (rr - l) * 200).toInt(), ((y - t) / (b - t) * 150).toInt())
        }
        assertEquals("Mox Pearl", r.recognize(lines, photo(::smooth))!!.name)
        assertEquals("Mox Jet", r.recognize(lines, photo { x, y -> smooth(y * 2 + 50, x / 2) })!!.name)
        // Sin ilustración que compare, no se arriesga.
        assertNull(r.recognize(lines, photo { _, _ -> 0x808080 }))
    }

    @Test fun toleratesColorCastAndGlare() {
        val a = com.hernan.mtgscanner.scan.ArtSignature.compute(0f, 0f, 200f, 150f, ::smooth)
        val warm = com.hernan.mtgscanner.scan.ArtSignature.compute(0f, 0f, 200f, 150f) { x, y ->
            val c = smooth(x, y)
            fun ch(v: Int, gain: Double, add: Int) = (v * gain + add).toInt().coerceIn(0, 255)
            (ch((c shr 16) and 0xFF, 0.6, 110) shl 16) or (ch((c shr 8) and 0xFF, 0.6, 80) shl 8) or ch(c and 0xFF, 0.5, 40)
        }
        val other = com.hernan.mtgscanner.scan.ArtSignature.compute(0f, 0f, 200f, 150f) { x, y -> smooth(y * 2 + 50, x / 2) }
        assertTrue(a.similarity(warm) > 0.9, "con tinte ${a.similarity(warm)}")
        assertTrue(a.similarity(warm) - other.similarity(warm) > 0.15, "otra ${other.similarity(warm)}")
    }
}

class RotationTest {
    /** Gira una imagen del sensor como lo hace la cámara y comprueba que se deshace bien. */
    @Test fun uprightToSensorUndoesRotation() {
        val w = 4; val h = 3
        val sensor = Array(h) { y -> IntArray(w) { x -> y * 10 + x } }
        for (rotation in listOf(0, 90, 180, 270)) {
            // Imagen derecha: girar el sensor en sentido horario.
            val (uw, uh) = if (rotation % 180 == 0) w to h else h to w
            val upright = Array(uh) { yy -> IntArray(uw) { xx ->
                when (rotation) {
                    90 -> sensor[h - 1 - xx][yy]
                    180 -> sensor[h - 1 - yy][w - 1 - xx]
                    270 -> sensor[xx][w - 1 - yy]
                    else -> sensor[yy][xx]
                }
            } }
            for (yy in 0 until uh) for (xx in 0 until uw) {
                val (sx, sy) = com.hernan.mtgscanner.scan.uprightToSensor(xx, yy, rotation, w, h)
                assertEquals(upright[yy][xx], sensor[sy][sx], "rotación $rotation en ($xx,$yy)")
            }
        }
    }
}

class ArtRegionTest {
    @Test fun artIsBetweenNameAndTypeLineAcrossTheRulesText() {
        val lines = listOf(
            OcrLine("Lightning Bolt", 120, 100, 520, 130),
            OcrLine("Instant", 120, 620, 330, 650),
            OcrLine("Lightning Bolt deals 3 damage to any target.", 110, 700, 960, 730),
            OcrLine("\"The sparkmage shrieked...\"", 110, 740, 900, 770),
        )
        val r = FrameRecognizer.artRegion(lines, 0)!!
        assertTrue(r.top > 130 && r.bottom < 620)
        assertTrue(r.left >= 110 && r.right <= 960)
        assertTrue((r.right - r.left) > (r.bottom - r.top)) // la ilustración es apaisada
    }

    @Test fun noTypeLineNoRegion() =
        assertNull(FrameRecognizer.artRegion(listOf(OcrLine("Lightning Bolt", 120, 100, 520, 130)), 0))
}

class CollectionExportTest {
    private fun group(name: String, set: String, num: String, qty: Int, review: Boolean = false,
                      foil: Boolean = false, lang: String = "en", price: Double? = 1.5) =
        com.hernan.mtgscanner.data.CollectionGroup(
            cardId = "$set-$num", name = name, setCode = set, collectorNumber = num, foil = foil,
            condition = "NM", lang = lang, quantity = qty, needsReview = review, unitPrice = price, lastEntryId = 1,
        )

    private val export = com.hernan.mtgscanner.data.CollectionExport
    private val groups = listOf(
        group("Swamp", "m20", "276", 2, review = true, price = 0.1),
        group("Swamp", "m20", "276", 1, price = 0.1),                       // misma impresión, ya revisada
        group("Borborygmos, Enraged", "gtc", "143", 1, foil = true, lang = "es", price = null),
        group("Lightning Bolt", "m11", "149", 4, price = 1.25),
    )
    private val lines = export.lines(groups, { it.uppercase() + " set" })

    @Test fun reviewedAndPendingCopiesAreMerged() {
        assertEquals(3, lines.size)
        assertEquals(3, lines.single { it.name == "Swamp" }.quantity)
    }

    @Test fun csvQuotesCommasAndComputesTotals() {
        val csv = export.csv(lines, com.hernan.mtgscanner.data.Currency.EUR).split("\r\n")
        assertEquals("Cantidad,Nombre,Edición,Código,Número,Idioma,Estado,Foil,Mazo,Por revisar,Precio unidad (EUR),Precio total (EUR),Scryfall ID,Para cambio,Precio de compra (EUR)", csv[0])
        assertEquals("1,\"Borborygmos, Enraged\",GTC set,GTC,143,ES,NM,sí,,,,,gtc-143,,", csv[1])
        assertEquals("4,Lightning Bolt,M11 set,M11,149,EN,NM,no,,,1.25,5.00,m11-149,,", csv[2])
    }

    @Test fun moxfieldFormat() {
        val rows = export.moxfield(lines).split("\r\n")
        assertEquals("Count,Tradelist Count,Name,Edition,Condition,Language,Foil,Tags,Last Modified,Collector Number,Purchase Price", rows[0])
        assertEquals("1,0,\"Borborygmos, Enraged\",gtc,Near Mint,Spanish,foil,,,143,", rows[1])
    }

    @Test fun textList() {
        assertEquals(
            "1 Borborygmos, Enraged (GTC) 143 *F* ES\n4 Lightning Bolt (M11) 149\n3 Swamp (M20) 276\n",
            export.text(lines),
        )
    }
}

class CollectionImportTest {
    private val import = com.hernan.mtgscanner.data.CollectionImport
    private val export = com.hernan.mtgscanner.data.CollectionExport
    private val borborygmos = card("Borborygmos, Enraged", "gtc", "143", "2013-02-01")
    private val delver = card("Delver of Secrets // Insectile Aberration", "isd", "51", "2011-09-30")
    private val all = BOLTS + SHOCK + borborygmos + delver
    private val spanish = mapOf("relampago" to "Lightning Bolt", "descarga" to "Shock")

    private val lookup = object : com.hernan.mtgscanner.data.CollectionImport.Lookup {
        override fun byId(id: String) = all.firstOrNull { it.id == id }
        override fun bySetAndNumber(setCode: String, numberNorm: String) =
            all.firstOrNull { it.setCode == setCode && it.numberNorm == numberNorm }
        override fun printingsOf(name: String): List<CardPrinting> {
            val n = NameMatcher.normalize(name)
            val english = spanish[n] ?: all.firstOrNull {
                NameMatcher.normalize(it.name) == n || NameMatcher.normalize(it.name.substringBefore(" // ")) == n
            }?.name
            return all.filter { it.name == english }
        }
        override fun setCode(value: String): String? =
            value.lowercase().takeIf { c -> all.any { it.setCode == c } }
                ?: all.firstOrNull { it.setName.equals(value.removeSuffix(" set"), ignoreCase = true) }?.setCode
        override fun languageOfName(name: String) = "es".takeIf { NameMatcher.normalize(name) in spanish }
    }

    private fun resolve(text: String) = import.resolve(import.parse(text), lookup)

    /** La copia de seguridad (nuestro CSV) vuelve a dar exactamente lo mismo, con mazos y revisión. */
    @Test fun ownCsvRoundTrip() {
        fun g(c: CardPrinting, qty: Int, deck: Long?, review: Boolean = false, foil: Boolean = false, lang: String = "en") =
            com.hernan.mtgscanner.data.CollectionGroup(
                cardId = c.id, name = c.name, setCode = c.setCode, collectorNumber = c.collectorNumber, foil = foil,
                condition = "EX", lang = lang, quantity = qty, needsReview = review, unitPrice = 1.0, lastEntryId = 1, deckId = deck,
            )
        val groups = listOf(
            g(BOLTS[3], 2, deck = 7), g(BOLTS[3], 1, deck = null), g(BOLTS[3], 1, deck = null, review = true),
            g(borborygmos, 1, deck = 7, foil = true, lang = "es"),
        )
        val csv = export.csv(export.lines(groups, { "$it set" }, { if (it == 7L) "Rojo, agresivo" else null }, detailed = true),
            com.hernan.mtgscanner.data.Currency.EUR)
        val r = resolve("﻿" + csv)

        assertTrue(r.failed.isEmpty())
        assertEquals(5, r.cards)
        assertEquals(listOf("Rojo, agresivo"), r.decks)
        val bolts = r.items.filter { it.card == BOLTS[3] }
        assertEquals(2, bolts.single { it.deck == "Rojo, agresivo" }.quantity)
        assertEquals(1, bolts.single { it.deck == null && it.needsReview }.quantity)
        assertEquals(1, bolts.single { it.deck == null && !it.needsReview }.quantity)
        val b = r.items.single { it.card == borborygmos }
        assertTrue(b.foil)
        assertEquals("es", b.lang)
        assertEquals("EX", b.condition)
    }

    /** El precio de compra y las cartas para cambio también vuelven de la copia de seguridad. */
    @Test fun paidAndTradeRoundTrip() {
        val g = com.hernan.mtgscanner.data.CollectionGroup(
            cardId = BOLTS[3].id, name = BOLTS[3].name, setCode = BOLTS[3].setCode, collectorNumber = BOLTS[3].collectorNumber,
            foil = false, condition = "NM", lang = "en", quantity = 3, needsReview = false, unitPrice = 2.0, lastEntryId = 1,
            forTrade = true, paidTotal = 4.5, paidCount = 3,
        )
        for (english in listOf(false, true)) {
            val csv = export.csv(export.lines(listOf(g), { "$it set" }, detailed = true), com.hernan.mtgscanner.data.Currency.EUR, english)
            val item = resolve(csv).items.single()
            assertEquals(3, item.quantity)
            assertTrue(item.forTrade)
            assertEquals(1.5, item.paid)
            assertEquals("EUR", item.paidCurrency)
        }
    }

    /** ManaBox: "Purchase price" con su moneda en otra columna. */
    @Test fun manaboxPurchasePrice() {
        val r = resolve("Name,Set code,Collector number,Quantity,Purchase price,Purchase price currency\nLightning Bolt,m11,149,2,\"1,25\",EUR\n")
        val item = r.items.single()
        assertEquals(1.25, item.paid)
        assertEquals("EUR", item.paidCurrency)
        assertTrue(!item.forTrade)
    }

    /** Moxfield: "Tradelist Count" menor que el total separa las copias de cambio. */
    @Test fun moxfieldTradelistSplits() {
        val r = resolve("Count,Tradelist Count,Name,Edition,Collector Number\n4,1,Lightning Bolt,m11,149\n")
        assertEquals(4, r.cards)
        assertEquals(1, r.items.single { it.forTrade }.quantity)
        assertEquals(3, r.items.single { !it.forTrade }.quantity)
    }

    /** La copia exportada con la app en inglés también se importa igual. */
    @Test fun englishBackupRoundTrip() {
        val g = com.hernan.mtgscanner.data.CollectionGroup(
            cardId = borborygmos.id, name = borborygmos.name, setCode = "gtc", collectorNumber = "143", foil = true,
            condition = "EX", lang = "es", quantity = 2, needsReview = true, unitPrice = 1.0, lastEntryId = 1, deckId = 3,
        )
        val csv = export.csv(export.lines(listOf(g), { "Gatecrash" }, { "Gruul" }, detailed = true),
            com.hernan.mtgscanner.data.Currency.EUR, english = true)
        assertTrue(csv.startsWith("Quantity,Name,Set name,Set code,Number,Language,Condition,Foil,Deck,Needs review,"))
        val item = resolve(csv).items.single()
        assertEquals(borborygmos, item.card)
        assertEquals(2, item.quantity)
        assertTrue(item.foil && item.needsReview)
        assertEquals("Gruul", item.deck)
        assertEquals("es", item.lang)
    }

    @Test fun moxfieldCsv() {
        val r = resolve(
            "Count,Tradelist Count,Name,Edition,Condition,Language,Foil,Tags,Last Modified,Collector Number\r\n" +
                "4,0,Lightning Bolt,m10,Near Mint,Spanish,,,,146\r\n" +
                "1,0,\"Borborygmos, Enraged\",gtc,Good (Lightly Played),English,foil,,,143\r\n"
        )
        assertEquals(listOf(4, 1), r.items.map { it.quantity })
        assertEquals(BOLTS[4], r.items[0].card)
        assertEquals("es", r.items[0].lang)
        assertEquals("EX", r.items[1].condition)
        assertTrue(r.items[1].foil)
        assertFalse(r.items.any { it.needsReview })
    }

    @Test fun manaBoxCsvWithScryfallId() {
        val r = resolve(
            "Name,Set code,Set name,Collector number,Foil,Rarity,Quantity,ManaBox ID,Scryfall ID,Purchase price,Misprint,Altered,Condition,Language,Purchase price currency\n" +
                "Shock,M20,Core Set 2020,163,normal,common,3,1,m20-163,0.1,false,false,near_mint,en,EUR\n" +
                "Lightning Bolt,M11,Magic 2011,149,foil,common,1,2,,0.1,false,false,light_played,es,EUR\n"
        )
        assertEquals(SHOCK[0], r.items[0].card)
        assertEquals(3, r.items[0].quantity)
        assertEquals(BOLTS[3], r.items[1].card)
        assertTrue(r.items[1].foil)
        assertEquals("LP", r.items[1].condition)
    }

    /** Excel en español guarda con punto y coma; las ediciones pueden venir por nombre. */
    @Test fun semicolonsAndSetNames() {
        val r = resolve("Cantidad;Nombre;Edición;Número\n2;Lightning Bolt;M10;146\n1;Relámpago;;\n")
        assertEquals(BOLTS[4], r.items[0].card)
        assertFalse(r.items[0].needsReview)
        // Solo el nombre (en español): la impresión más común, por revisar.
        assertEquals("Lightning Bolt", r.items[1].card.name)
        assertTrue(r.items[1].needsReview)
        assertEquals("es", r.items[1].lang) // escrita en español
        assertEquals("en", r.items[0].lang)
    }

    @Test fun textListsAndDeckFormats() {
        val r = resolve(
            """
            Deck
            4 Lightning Bolt (M11) 149
            2x Borborygmos, Enraged [GTC] *F* ES
            1 Delver of Secrets
            // comentario

            Sideboard
            3 Shock
            1 Carta Que No Existe
            """.trimIndent()
        )
        assertEquals(listOf(BOLTS[3], borborygmos, delver, SHOCK[0]), r.items.map { it.card })
        assertEquals(listOf(4, 2, 1, 3), r.items.map { it.quantity })
        assertTrue(r.items[1].foil)
        assertEquals("es", r.items[1].lang)
        assertEquals(listOf(9), r.failed.map { it.line })
    }

    /** "¿Qué me falta?": por nombre, en cualquier edición, sumando las líneas repetidas. */
    @Test fun deckCheck() {
        val r = com.hernan.mtgscanner.data.DeckCheck.check(
            resolve("4 Lightning Bolt\n2 Shock\n1 Delver of Secrets\nSideboard\n2 Shock\n1 Carta Inventada\n"),
            ownedByName = mapOf("Lightning Bolt" to 5, "Shock" to 1),
        )
        assertEquals(listOf("Delver of Secrets // Insectile Aberration", "Shock", "Lightning Bolt"), r.lines.map { it.name })
        assertEquals(listOf(1, 3, 0), r.lines.map { it.missing })
        assertEquals(9, r.wantedCards)
        assertEquals(5, r.ownedCards)          // 4 Bolt (sobra uno) + 1 Shock
        assertEquals(4, r.missingCards)
        assertEquals(1, r.failed.size)
        assertEquals("1 Delver of Secrets // Insectile Aberration\n3 Shock", r.missingAsText())
        assertEquals(1.0 * 1 + 1.0 * 3, r.missingCost { it.prices.eur }!!, 1e-9)
    }

    /** Legalidad de un mazo: todas sus cartas legales; las restringidas, con una sola copia. */
    @Test fun deckLegality() {
        val L = com.hernan.mtgscanner.data.Legality
        fun bits(vararg s: Pair<String, Int>) = s.sumOf { (f, v) -> v shl (2 * L.FORMATS.indexOf(f)) }
        val bolt = card("Lightning Bolt", "m11", "149", "2010-07-16").copy(legality = bits("modern" to 1, "legacy" to 1, "vintage" to 1))
        val lotus = card("Black Lotus", "lea", "232", "1993-08-05").copy(legality = bits("legacy" to 3, "vintage" to 2))
        fun check(vararg items: Pair<CardPrinting, Int>) = com.hernan.mtgscanner.data.DeckCheck.check(
            com.hernan.mtgscanner.data.CollectionImport.Result(items.map { (c, n) ->
                com.hernan.mtgscanner.data.CollectionImport.Item(c, n, false, "NM", "en", false, null)
            }, emptyList()), emptyMap())
        assertEquals(listOf("modern", "legacy", "vintage"), check(bolt to 4).legalFormats())
        assertEquals(listOf("vintage"), check(bolt to 4, lotus to 1).legalFormats())
        assertEquals(emptyList<String>(), check(bolt to 4, lotus to 2).legalFormats()) // restringida con 2 copias
        // Copias: en Commander una de cada; en los demás, cuatro; las básicas, las que quieras.
        val boltCmd = bolt.copy(legality = bolt.legality or bits("commander" to 1))
        assertEquals(listOf("modern", "legacy", "vintage", "commander"), check(boltCmd to 1).legalFormats())
        assertEquals(listOf("modern", "legacy", "vintage"), check(boltCmd to 4).legalFormats())
        assertEquals(emptyList<String>(), check(boltCmd to 5).legalFormats())
        val island = card("Island", "m11", "234", "2010-07-16").copy(legality = bits("modern" to 1, "commander" to 1))
        assertEquals(listOf("modern", "commander"), check(island to 30).legalFormats())
        assertEquals(com.hernan.mtgscanner.data.Legality.Status.BANNED, L.status(lotus.legality, "legacy"))
        assertFalse(L.playable(lotus.legality, "legacy"))
    }

    /** Nuestra propia lista de texto también se puede importar. */
    @Test fun ownTextExport() {
        val r = resolve("1 Borborygmos, Enraged (GTC) 143 *F* ES\n4 Lightning Bolt (M11) 149\n")
        assertEquals(listOf(borborygmos, BOLTS[3]), r.items.map { it.card })
        assertTrue(r.items[0].foil && r.items[0].lang == "es")
        assertFalse(r.items[1].foil)
    }

    /** Un número que no cuadra con el nombre no gana: se busca por nombre y edición. */
    @Test fun wrongNumberFallsBackToName() {
        val r = resolve("Count,Name,Edition,Collector Number\n1,Lightning Bolt,m20,163\n")
        assertEquals("Lightning Bolt", r.items.single().card.name)
        assertTrue(r.items.single().needsReview)
    }
}

class SetSymbolsTest {
    /** Símbolo de prueba: una figura oscura (según [shape]) sobre fondo claro. */
    private fun ref(w: Int, h: Int, shape: (x: Int, y: Int) -> Boolean) =
        com.hernan.mtgscanner.scan.SymbolRef(w, h, FloatArray(w * h * 3) { i ->
            val p = i / 3
            if (shape(p % w, p / w)) 0.1f else 0.9f
        })

    private val cross = ref(20, 20) { x, y -> x in 8..11 || y in 8..11 }
    private val ring = ref(20, 20) { x, y -> ((x - 10) * (x - 10) + (y - 10) * (y - 10)) in 36..81 }

    /** Ventana de 120×60 con [r] pegado en (x0, y0), a escala [scale], y algo de ruido. */
    private fun window(r: com.hernan.mtgscanner.scan.SymbolRef, x0: Int, y0: Int, scale: Float = 1f): com.hernan.mtgscanner.scan.SymbolWindow {
        val w = 120; val h = 60
        val rnd = kotlin.random.Random(1)
        val rgb = FloatArray(w * h * 3) { 0.85f + rnd.nextFloat() * 0.1f }
        val sw = (r.w * scale).toInt(); val sh = (r.h * scale).toInt()
        for (y in 0 until sh) for (x in 0 until sw) for (c in 0 until 3) {
            val sx = (x / scale).toInt().coerceAtMost(r.w - 1); val sy = (y / scale).toInt().coerceAtMost(r.h - 1)
            rgb[((y0 + y) * w + x0 + x) * 3 + c] = r.rgb[(sy * r.w + sx) * 3 + c] + rnd.nextFloat() * 0.05f
        }
        return com.hernan.mtgscanner.scan.SymbolWindow(w, h, rgb)
    }

    @Test fun findsTheSymbolAnywhereAndAtOtherSizes() {
        val s = com.hernan.mtgscanner.scan.SetSymbols
        assertTrue(s.score(window(cross, 73, 21), cross) > 0.9)
        assertTrue(s.score(window(cross, 5, 30, scale = 1.12f), cross) > 0.8)
        assertTrue(s.score(window(cross, 40, 10), ring) < 0.6)
    }

    @Test fun locatesOnceThenComparesNearby() {
        val s = com.hernan.mtgscanner.scan.SetSymbols
        val win = window(cross, 73, 21)
        val (cx, cy) = s.locate(win, listOf(ring, cross))!!
        assertEquals(83f, cx, 3f)
        assertEquals(31f, cy, 3f)
        assertTrue(s.scoreNear(win, cross, cx, cy) > 0.9)
        assertTrue(s.scoreNear(win, ring, cx, cy) < 0.6)
    }

    @Test fun kindsAndTwins() {
        val symbols = com.hernan.mtgscanner.scan.SetSymbols(
            mapOf("m11|common|2003" to cross, "m12|common|2003" to ring), noSymbol = setOf("lea"), otherSymbol = setOf("chr"),
            icons = mapOf("m11" to "i_m11.svg", "pm11" to "i_m11.svg", "m12" to "i_m12.svg"),
        )
        assertEquals(com.hernan.mtgscanner.scan.SetSymbols.Kind.OWN, symbols.kind("m11", "common", "2003"))
        assertEquals(com.hernan.mtgscanner.scan.SetSymbols.Kind.UNKNOWN, symbols.kind("m11", "rare", "2003"))
        assertEquals(com.hernan.mtgscanner.scan.SetSymbols.Kind.UNKNOWN, symbols.kind("m11", "common", "2003x"))
        assertEquals(com.hernan.mtgscanner.scan.SetSymbols.Kind.NONE, symbols.kind("lea", "common", "1993"))
        assertEquals(com.hernan.mtgscanner.scan.SetSymbols.Kind.OTHER, symbols.kind("chr", "common", "1993"))
        assertTrue(symbols.sameIcon("m11", "pm11"))
        assertFalse(symbols.sameIcon("m11", "m12"))
        assertTrue(symbols.similarity(cross, cross) > 0.95)
        assertTrue(symbols.similarity(cross, ring) < 0.8)
    }
}

class SetCompletionTest {
    private val sc = com.hernan.mtgscanner.data.SetCompletion

    @Test fun countsMainSetAndExtras() {
        val cards = listOf("a" to "1", "b" to "2", "c" to "3", "d" to "4", "x" to "250", "y" to "12a")
        val p = sc.progress("tst", "Test", null, setSize = 4, cards = cards, ownedIds = setOf("a", "c", "x"))
        assertEquals(4, p.total)
        assertEquals(2, p.owned)
        assertEquals(1, p.extras)
        assertEquals(50, p.percent)
    }

    /** Sin total impreso conocido, cuentan todas. */
    @Test fun withoutPrintedSizeAllCount() {
        val p = sc.progress("pro", "Promos", null, setSize = null, cards = listOf("a" to "1", "b" to "2p"), ownedIds = setOf("b"))
        assertEquals(2, p.total)
        assertEquals(1, p.owned)
        assertEquals(0, p.extras)
    }
}
