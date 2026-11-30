package com.naruto.minipet

import org.junit.Assert.*
import org.junit.Test

class PetConfigTest {
    @Test
    fun actionsContainExpectedKeysAndValidLabels() {
        val required = listOf(
            "character", "music", "torch", "wifi", "data", "bluetooth",
            "volume", "brightness", "pause", "walk", "hide", "system"
        )
        for (key in required) {
            assertTrue("Missing action $key", key in actions)
        }
        for ((key, label) in actions) {
            assertTrue("Blank key", key.isNotBlank())
            assertTrue("Label out of range for $key", label.length in 1..48)
        }
    }

    @Test
    fun palettesHaveValidHexColors() {
        assertTrue(palettes.isNotEmpty())
        for ((name, hex) in palettes) {
            assertTrue("Blank palette name", name.isNotBlank())
            assertTrue("Invalid hex $hex", hex.matches(Regex("^#[0-9A-Fa-f]{6}$")))
        }
    }

    @Test
    fun compactLabelsAndTabsAndBackdropsArePreserved() {
        assertEquals("Character", compactLabel("Switch character"))
        assertEquals("Light", compactLabel("Flashlight"))
        assertEquals("Roam", compactLabel("Pause / resume"))
        assertEquals(listOf("Home", "Controller", "Settings"), tabs)
        assertEquals(
            listOf(
                "Konoha festival",
                "Concert hall",
                "Moon garden",
                "Sakura dusk",
                "Uchiha night",
                "Chakra dawn"
            ),
            StageBackdrop.builtIn
        )
    }
}
