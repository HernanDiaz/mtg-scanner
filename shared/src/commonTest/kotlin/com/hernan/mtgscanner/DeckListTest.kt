package com.hernan.mtgscanner

import com.hernan.mtgscanner.data.Catalog
import com.hernan.mtgscanner.data.DeckList
import com.hernan.mtgscanner.data.DeckList.Section.COMMANDER
import com.hernan.mtgscanner.data.DeckList.Section.MAIN
import com.hernan.mtgscanner.data.DeckList.Section.SIDE
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class DeckListTest {
    private fun cards(text: String) = text.lines().filter { it.isNotBlank() }

    @Test fun sectionsWithHeaders() {
        val parts = DeckList.sections("Commander\n1 Krenko, Mob Boss\n\nDeck\n1 Sol Ring\n30 Mountain\n\nSIDEBOARD:\n2 Pyroblast\n\nMaybeboard\n1 Goblin Guide")
        assertEquals(listOf(COMMANDER, MAIN, SIDE), parts.map { it.first })
        assertEquals(listOf("1 Sol Ring", "30 Mountain"), cards(parts[1].second))
        assertEquals(listOf("2 Pyroblast"), cards(parts[2].second))
    }

    @Test fun blankLineStartsTheSideboardWithoutHeaders() {
        val parts = DeckList.sections("4 Lightning Bolt\n20 Mountain\n\n3 Smash to Smithereens\n")
        assertEquals(listOf(MAIN, SIDE), parts.map { it.first })
        assertEquals(listOf("3 Smash to Smithereens"), cards(parts[1].second))
        // Con cabeceras, una línea vacía no cambia de sección.
        assertEquals(listOf(MAIN), DeckList.sections("Deck\n4 Lightning Bolt\n\n20 Mountain").map { it.first })
    }

    @Test fun kinds() {
        assertEquals(DeckList.Kind.CREATURE, DeckList.kind("Legendary Creature — Goblin Warrior"))
        assertEquals(DeckList.Kind.LAND, DeckList.kind("Land Creature — Forest Dryad"))
        assertEquals(DeckList.Kind.ARTIFACT, DeckList.kind("Artifact"))
        assertEquals(DeckList.Kind.CREATURE, DeckList.kind("Artifact Creature — Golem"))
        assertEquals(DeckList.Kind.INSTANT, DeckList.kind("Kindred Instant — Goblin"))
        assertEquals(DeckList.Kind.OTHER, DeckList.kind(null))
        assertEquals("2RR", DeckList.shortCost("{2}{R}{R}"))
        assertEquals("G/U", DeckList.shortCost("{G/U}"))
    }

    @Test fun ownedCopiesAreSharedOutAndCurve() {
        val oracle = mapOf(
            "Lightning Bolt" to Catalog.Oracle(1.0, "{R}", "Instant"),
            "Mountain" to Catalog.Oracle(0.0, "", "Basic Land — Mountain"),
            "Inferno Titan" to Catalog.Oracle(6.0, "{4}{R}{R}", "Creature — Giant"),
            "Emrakul, the Aeons Torn" to Catalog.Oracle(15.0, "{15}", "Legendary Creature — Eldrazi"),
        )
        val entries = listOf(
            DeckList.Entry("Lightning Bolt", SIDE, 2),
            DeckList.Entry("Lightning Bolt", MAIN, 4),
            DeckList.Entry("Mountain", MAIN, 20),
            DeckList.Entry("Inferno Titan", MAIN, 1),
            DeckList.Entry("Emrakul, the Aeons Torn", MAIN, 1),
        )
        // 3 Bolt en el mazo y 2 más fuera: el principal tiene 3 + 1 de fuera; el banquillo, 1 de fuera y le falta 1.
        val lines = DeckList.lines(entries, mapOf("Lightning Bolt" to 3, "Mountain" to 20), mapOf("Lightning Bolt" to 5, "Mountain" to 25),
            printing = { null }, oracle = oracle::get)
        val main = lines.first { it.name == "Lightning Bolt" && it.entry.section == MAIN }
        val side = lines.first { it.name == "Lightning Bolt" && it.entry.section == SIDE }
        assertEquals(Triple(3, 1, 0), Triple(main.inDeck, main.elsewhere, main.missing))
        assertEquals(Triple(0, 1, 1), Triple(side.inDeck, side.elsewhere, side.missing))
        assertEquals(1, lines.first { it.name == "Inferno Titan" }.missing)
        assertContentEquals(intArrayOf(0, 4, 0, 0, 0, 0, 1, 1), DeckList.curve(lines))
        assertEquals((4 * 1.0 + 6 + 15) / 6, DeckList.averageCmc(lines)!!, 1e-9)
    }

    @Test fun textRoundTrip() {
        val entries = listOf(DeckList.Entry("Sol Ring", MAIN, 1), DeckList.Entry("Krenko, Mob Boss", COMMANDER, 1),
            DeckList.Entry("Pyroblast", SIDE, 2))
        val text = DeckList.toText(entries)
        assertEquals("Commander\n1 Krenko, Mob Boss\n\nDeck\n1 Sol Ring\n\nSideboard\n2 Pyroblast", text)
        assertEquals(listOf(COMMANDER, MAIN, SIDE), DeckList.sections(text).map { it.first })
    }

    @Test fun commanderColorIdentity() {
        val id = mapOf("Ezuri, Renegade Leader" to "G", "Counterspell" to "U", "Sol Ring" to "", "Llanowar Elves" to "G")
        fun deck(vararg e: DeckList.Entry) = DeckList.lines(e.toList(), emptyMap(), emptyMap(), { null },
            { n -> id[n]?.let { Catalog.Oracle(1.0, "", "", it) } })
        val ezuri = DeckList.Entry("Ezuri, Renegade Leader", COMMANDER, 1)
        val ok = deck(ezuri, DeckList.Entry("Sol Ring", MAIN, 1), DeckList.Entry("Llanowar Elves", MAIN, 1))
        assertEquals(emptyList(), DeckList.outsideIdentity(ok))
        val bad = deck(ezuri, DeckList.Entry("Counterspell", MAIN, 1), DeckList.Entry("Sol Ring", MAIN, 1),
            DeckList.Entry("Counterspell", SIDE, 1))
        assertEquals(listOf("Counterspell"), DeckList.outsideIdentity(bad).map { it.name })
        // Sin comandante, o sin datos de identidad, no se juzga.
        assertEquals(emptyList(), DeckList.outsideIdentity(deck(DeckList.Entry("Counterspell", MAIN, 1))))
        assertEquals(emptyList(), DeckList.outsideIdentity(deck(DeckList.Entry("Unknown", COMMANDER, 1), DeckList.Entry("Counterspell", MAIN, 1))))
    }
}
