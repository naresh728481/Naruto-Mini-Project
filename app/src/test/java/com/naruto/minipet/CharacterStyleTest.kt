package com.naruto.minipet

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class CharacterStyleTest {

    @Test
    fun allFifteenStylesHaveUniqueAssetsLabelsAndValidAccents() {
        assertEquals(15, CharacterStyle.entries.size)
        val assets = CharacterStyle.entries.map { it.asset }.toSet()
        val labels = CharacterStyle.entries.map { it.label }.toSet()
        assertEquals(15, assets.size)
        assertEquals(15, labels.size)
        for (style in CharacterStyle.entries) {
            assertTrue(style.accentHex.matches(Regex("^#[0-9A-Fa-f]{6}$")))
            assertTrue(style.persona.isNotBlank())
            assertTrue(style.stride > 0f)
            assertTrue(style.climb > 0f)
            assertTrue(style.tempo > 0f)
        }
    }

    @Test
    fun fromResolvesByLabelOrNameAndDefaultsToNaruto() {
        assertEquals(CharacterStyle.HINATA, CharacterStyle.from("Hinata"))
        assertEquals(CharacterStyle.EDWARD, CharacterStyle.from("Edward Elric"))
        assertEquals(CharacterStyle.GOJO, CharacterStyle.from("gojo"))
        assertEquals(CharacterStyle.NARUTO, CharacterStyle.from("nonexistent"))
    }

    @Test
    fun chooseAlwaysReturnsDigitInZeroToNine() {
        val rng = Random(123)
        for (style in CharacterStyle.entries) {
            repeat(25) {
                val choice = style.choose(rng)
                assertTrue(choice in 0..9)
            }
        }
    }

    @Test
    fun petProfileFromDefaultsToBalanced() {
        assertEquals(PetProfile.SAVER, PetProfile.from("SAVER"))
        assertEquals(PetProfile.BOOST, PetProfile.from("BOOST"))
        assertEquals(PetProfile.BALANCED, PetProfile.from("unknown"))
    }
}
