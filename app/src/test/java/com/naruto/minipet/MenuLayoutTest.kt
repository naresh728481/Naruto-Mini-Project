package com.naruto.minipet

import org.junit.Assert.*
import org.junit.Test

class MenuLayoutTest {
    private fun assertValidSlots(
        slots: List<Slot>,
        expectedCount: Int,
        w: Int,
        h: Int,
        pet: Slot,
        petSize: Int,
        size: Int,
        gap: Int
    ) {
        assertEquals(expectedCount, slots.size)
        slots.forEachIndexed { i, p ->
            assertTrue("Slot $i out of horizontal bounds: $p", p.x in 0..w - size)
            assertTrue("Slot $i out of vertical bounds: $p", p.y in 0..h - size)
            fun apart(other: Slot, otherSize: Int) =
                p.x + size + gap <= other.x ||
                    p.y + size + gap <= other.y ||
                    p.x >= other.x + otherSize + gap ||
                    p.y >= other.y + otherSize + gap
            assertTrue("Slot $i overlaps pet $pet: $p", apart(pet, petSize))
            assertTrue("Slot $i overlaps earlier slot", slots.take(i).all { apart(it, size) })
        }
    }

    @Test
    fun layoutsFitNineWindowsAndExcludePetInBothOrientations() {
        for ((w, h) in listOf(400 to 820, 820 to 400)) {
            for (layout in listOf("Radial", "Arc", "Grid", "Dock")) {
                for (x in listOf(0, w / 2 - 42, w - 84)) {
                    for (y in listOf(0, h / 2 - 42, h - 84)) {
                        val pet = Slot(x, y)
                        val slots = menuSlots(w, h, pet, 84, 62, 6, 9, layout, "Auto")
                        assertValidSlots(slots, 9, w, h, pet, 84, 62, 6)
                    }
                }
            }
        }
    }

    @Test
    fun layoutsFitTwelveWindowsNearEdgesAndCornersWithoutOverlap() {
        for ((w, h) in listOf(400 to 820, 820 to 400)) {
            for (layout in listOf("Radial", "Arc", "Grid", "Dock")) {
                for (pos in listOf("Auto", "Above", "Below")) {
                    for (pet in listOf(Slot(0, 0), Slot(w - 84, 0), Slot(0, h - 84), Slot(w - 84, h - 84))) {
                        val slots = menuSlots(w, h, pet, 84, 62, 6, 12, layout, pos)
                        assertValidSlots(slots, 12, w, h, pet, 84, 62, 6)
                    }
                }
            }
        }
    }

    @Test
    fun radialNearEdgesStaysClusteredWithoutScattering() {
        val w = 1080
        val h = 2196
        val petSize = 208
        val size = 153
        val gap = 15
        for (pet in listOf(Slot(872, 680), Slot(0, 100), Slot(414, 0), Slot(872, 0))) {
            val slots = menuSlots(w, h, pet, petSize, size, gap, 10, "Radial", "Auto")
            assertValidSlots(slots, 10, w, h, pet, petSize, size, gap)
            val cx = pet.x + petSize / 2
            val cy = pet.y + petSize / 2
            val maxRadius = (petSize + size) * 2.1 + gap * 4
            slots.forEachIndexed { i, p ->
                val sx = p.x + size / 2
                val sy = p.y + size / 2
                val dist = kotlin.math.hypot((sx - cx).toDouble(), (sy - cy).toDouble())
                assertTrue("Slot $i scattered too far from edge pet $pet: dist=$dist", dist <= maxRadius)
            }
        }
    }

    @Test
    fun adaptiveMenuSwitchesBetweenWheelAndSlimEdgeMenusWithoutGoingOffScreen() {
        val w = 1080
        val h = 2196
        val petSize = 208
        val wheelBtn = 144
        val edgeBtn = 100
        val gap = 15
        val edgePad = 20

        fun assertAdaptiveValid(layout: AdaptiveMenuLayout, pet: Slot) {
            assertEquals(8, layout.slotsInPanel.size)
            assertTrue("Panel left offscreen: ${layout.panel}", layout.panel.x >= 0 && layout.panel.right <= w)
            assertTrue("Panel top offscreen: ${layout.panel}", layout.panel.y >= 0 && layout.panel.bottom <= h)
            val screenSlots = layout.screenSlots()
            screenSlots.forEachIndexed { i, s ->
                assertTrue("Slot $i out of X bounds: $s", s.x >= 0 && s.x + layout.buttonSize <= w)
                assertTrue("Slot $i out of Y bounds: $s", s.y >= 0 && s.y + layout.buttonSize <= h)
                val overlapsPet =
                    s.x < pet.x + petSize &&
                        s.x + layout.buttonSize > pet.x &&
                        s.y < pet.y + petSize &&
                        s.y + layout.buttonSize > pet.y
                assertFalse("Slot $i overlaps pet $pet: $s", overlapsPet)
            }
        }

        // Center -> circular radial wheel centered around pet
        val centerPet = Slot(436, 980)
        val centerLayout = computeAdaptiveMenu(w, h, centerPet, petSize, wheelBtn, edgeBtn, 8, gap, edgePad, 12, 15)
        assertEquals(AdaptiveMode.WHEEL, centerLayout.mode)
        assertEquals(EdgeAnchor.NONE, centerLayout.edgeAnchor)
        assertAdaptiveValid(centerLayout, centerPet)

        // Left / right edges -> slim vertical edge menu
        val leftPet = Slot(0, 980)
        val leftLayout = computeAdaptiveMenu(w, h, leftPet, petSize, wheelBtn, edgeBtn, 8, gap, edgePad, 12, 15)
        assertEquals(AdaptiveMode.VERTICAL_EDGE, leftLayout.mode)
        assertEquals(EdgeAnchor.LEFT, leftLayout.edgeAnchor)
        assertAdaptiveValid(leftLayout, leftPet)

        val rightPet = Slot(w - petSize, 980)
        val rightLayout = computeAdaptiveMenu(w, h, rightPet, petSize, wheelBtn, edgeBtn, 8, gap, edgePad, 12, 15)
        assertEquals(AdaptiveMode.VERTICAL_EDGE, rightLayout.mode)
        assertEquals(EdgeAnchor.RIGHT, rightLayout.edgeAnchor)
        assertAdaptiveValid(rightLayout, rightPet)

        // Top / bottom edges -> slim horizontal edge menu
        val topPet = Slot(436, 0)
        val topLayout = computeAdaptiveMenu(w, h, topPet, petSize, wheelBtn, edgeBtn, 8, gap, edgePad, 12, 15)
        assertEquals(AdaptiveMode.HORIZONTAL_EDGE, topLayout.mode)
        assertEquals(EdgeAnchor.TOP, topLayout.edgeAnchor)
        assertAdaptiveValid(topLayout, topPet)

        val bottomPet = Slot(436, h - petSize)
        val bottomLayout = computeAdaptiveMenu(w, h, bottomPet, petSize, wheelBtn, edgeBtn, 8, gap, edgePad, 12, 15)
        assertEquals(AdaptiveMode.HORIZONTAL_EDGE, bottomLayout.mode)
        assertEquals(EdgeAnchor.BOTTOM, bottomLayout.edgeAnchor)
        assertAdaptiveValid(bottomLayout, bottomPet)

        // Corners -> never clip or overflow on portrait or compact landscape
        for ((bw, bh) in listOf(1080 to 2196, 820 to 400)) {
            for (cornerPet in listOf(Slot(0, 0), Slot(bw - petSize, 0), Slot(0, bh - petSize), Slot(bw - petSize, bh - petSize))) {
                val layout = computeAdaptiveMenu(bw, bh, cornerPet, petSize, wheelBtn, edgeBtn, 8, gap, edgePad, 12, 15)
                assertTrue(layout.panel.x >= 0 && layout.panel.right <= bw)
                assertTrue(layout.panel.y >= 0 && layout.panel.bottom <= bh)
                assertEquals(8, layout.slotsInPanel.size)
            }
        }
    }

    @Test
    fun hitTestSupportsWheelSwipeCenterCancelAndEdgeBars() {
        val wheel = computeAdaptiveMenu(1080, 2196, Slot(436, 980), 208, 144, 100, 8, 15, 20, 12, 15)
        assertEquals(AdaptiveMode.WHEEL, wheel.mode)
        // Center cancel
        assertEquals(-1, hitTestAdaptiveMenu(wheel, wheel.petCenterInPanel.x.toFloat(), wheel.petCenterInPanel.y.toFloat()))
        // Direct hit and mid-ring polar swipe for every slice 0..7
        wheel.slotsInPanel.forEachIndexed { idx, slot ->
            val sx = slot.x + wheel.buttonSize / 2f
            val sy = slot.y + wheel.buttonSize / 2f
            assertEquals(idx, hitTestAdaptiveMenu(wheel, sx, sy))
            val dirX = sx - wheel.petCenterInPanel.x
            val dirY = sy - wheel.petCenterInPanel.y
            assertEquals(idx, hitTestAdaptiveMenu(wheel, wheel.petCenterInPanel.x + dirX * 0.92f, wheel.petCenterInPanel.y + dirY * 0.92f))
        }

        // Vertical edge bar hit/swipe test
        val vBar = computeAdaptiveMenu(1080, 2196, Slot(0, 980), 208, 144, 100, 8, 15, 20, 12, 15)
        assertEquals(AdaptiveMode.VERTICAL_EDGE, vBar.mode)
        vBar.slotsInPanel.forEachIndexed { idx, slot ->
            assertEquals(idx, hitTestAdaptiveMenu(vBar, vBar.panel.width / 2f, slot.y + vBar.buttonSize / 2f))
        }
        assertEquals(-1, hitTestAdaptiveMenu(vBar, vBar.panel.width * 3f, vBar.panel.height / 2f))

        // Horizontal edge bar hit/swipe test
        val hBar = computeAdaptiveMenu(1080, 2196, Slot(436, 2196 - 208), 208, 144, 100, 8, 15, 20, 12, 15)
        assertEquals(AdaptiveMode.HORIZONTAL_EDGE, hBar.mode)
        hBar.slotsInPanel.forEachIndexed { idx, slot ->
            assertEquals(idx, hitTestAdaptiveMenu(hBar, slot.x + hBar.buttonSize / 2f, hBar.panel.height / 2f))
        }
        assertEquals(-1, hitTestAdaptiveMenu(hBar, hBar.panel.width / 2f, hBar.panel.height * 3f))
    }

    @Test
    fun handlesZeroCountAndTinyBounds() {
        assertTrue(menuSlots(400, 820, Slot(100, 100), 84, 62, 6, 0, "Radial", "Auto").isEmpty())
        assertTrue(menuSlots(40, 820, Slot(0, 0), 84, 62, 6, 5, "Radial", "Auto").isEmpty())
        assertTrue(menuSlots(400, 40, Slot(0, 0), 84, 62, 6, 5, "Grid", "Auto").isEmpty())
    }
}
