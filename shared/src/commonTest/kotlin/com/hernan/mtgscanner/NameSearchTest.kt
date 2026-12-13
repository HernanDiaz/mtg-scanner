package com.hernan.mtgscanner

import com.hernan.mtgscanner.data.NameMatcher
import kotlin.test.Test
import kotlin.test.assertEquals

class NameSearchTest {
    /** La carta que se llama exactamente como lo escrito va la primera, antes que una doble con esa cara. */
    @Test fun exactNameFirst() {
        val m = NameMatcher(listOf(
            "lightningbolt" to "Emeritus of Conflict // Lightning Bolt",
            "lightningbolt" to "Lightning Bolt",
            "lightningaxe" to "Lightning Axe",
            "chainlightning" to "Chain Lightning",
        ))
        assertEquals(listOf("Lightning Bolt", "Emeritus of Conflict // Lightning Bolt"), m.search("lightning bolt"))
        assertEquals(listOf("Emeritus of Conflict // Lightning Bolt", "Lightning Axe", "Lightning Bolt", "Chain Lightning"),
            m.search("lightning"))
    }
}
