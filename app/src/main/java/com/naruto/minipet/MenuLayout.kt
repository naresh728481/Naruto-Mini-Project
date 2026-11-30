package com.naruto.minipet

import kotlin.math.*

internal data class Slot(val x: Int, val y: Int)

internal enum class AdaptiveMode { WHEEL, VERTICAL_EDGE, HORIZONTAL_EDGE }
internal enum class EdgeAnchor { NONE, LEFT, RIGHT, TOP, BOTTOM }

internal data class MenuBounds(val x: Int, val y: Int, val width: Int, val height: Int) {
    val right get() = x + width
    val bottom get() = y + height
}

internal data class AdaptiveMenuLayout(
    val mode: AdaptiveMode,
    val edgeAnchor: EdgeAnchor,
    val panel: MenuBounds,
    val petCenterInPanel: Slot,
    val slotsInPanel: List<Slot>,
    val buttonSize: Int,
    val wheelRadius: Int,
    val gap: Int,
    val capsulePadding: Int
) {
    fun screenSlots(): List<Slot> = slotsInPanel.map { Slot(panel.x + it.x, panel.y + it.y) }
}

/**
 * Computes the adaptive floating menu geometry:
 * - Centered circular radial wheel around the pet when away from screen edges
 * - Slim vertical edge dock when near the left or right edge
 * - Slim horizontal edge dock when near the top or bottom edge
 * Guarantees every slot and panel bound fits cleanly onscreen without overlapping the pet.
 */
internal fun computeAdaptiveMenu(
    areaW: Int,
    areaH: Int,
    pet: Slot,
    petSize: Int,
    wheelButtonSize: Int,
    edgeButtonSize: Int,
    count: Int,
    gap: Int,
    edgePad: Int,
    capsulePadding: Int,
    wheelGlowPad: Int
): AdaptiveMenuLayout {
    if (count <= 0 || areaW <= edgePad * 2 || areaH <= edgePad * 2) {
        return AdaptiveMenuLayout(
            AdaptiveMode.WHEEL, EdgeAnchor.NONE,
            MenuBounds(0, 0, 0, 0), Slot(0, 0), emptyList(), 0, 0, gap, capsulePadding
        )
    }

    val safePad = edgePad.coerceIn(0, min(areaW, areaH) / 6)
    val availW = (areaW - safePad * 2).coerceAtLeast(1)
    val availH = (areaH - safePad * 2).coerceAtLeast(1)
    val cx = (pet.x + petSize / 2).coerceIn(safePad, areaW - safePad)
    val cy = (pet.y + petSize / 2).coerceIn(safePad, areaH - safePad)

    // Compact radial wheel button size & radius so 8 items hug the pet cleanly without gaps.
    val wheelBtn = wheelButtonSize.coerceIn(max(24, petSize / 3), min(availW, availH) / 4)
    val minOrbitPet = (petSize + wheelBtn) / sqrt(2.0) + gap
    val minOrbitAdj = if (count >= 3) {
        (wheelBtn + gap) / (2.0 * sin(PI / count))
    } else {
        minOrbitPet
    }
    val wheelRadius = max(minOrbitPet, minOrbitAdj).roundToInt()
    val halfWheel = wheelRadius + wheelBtn / 2 + wheelGlowPad
    val wheelSpan = halfWheel * 2

    val leftClear = cx - safePad
    val rightClear = areaW - safePad - cx
    val topClear = cy - safePad
    val bottomClear = areaH - safePad - cy
    val minXClear = min(leftClear, rightClear)
    val minYClear = min(topClear, bottomClear)

    val fitsWheelSize = wheelSpan <= availW && wheelSpan <= availH
    val nearXEdge = minXClear < halfWheel
    val nearYEdge = minYClear < halfWheel

    if (fitsWheelSize && !nearXEdge && !nearYEdge) {
        val panelX = (cx - halfWheel).coerceIn(safePad, areaW - safePad - wheelSpan)
        val panelY = (cy - halfWheel).coerceIn(safePad, areaH - safePad - wheelSpan)
        val localCx = cx - panelX
        val localCy = cy - panelY
        val slots = List(count) { i ->
            val angle = -PI / 2 + 2.0 * PI * i / count
            Slot(
                (localCx + cos(angle) * wheelRadius - wheelBtn / 2.0).roundToInt(),
                (localCy + sin(angle) * wheelRadius - wheelBtn / 2.0).roundToInt()
            )
        }
        return AdaptiveMenuLayout(
            mode = AdaptiveMode.WHEEL,
            edgeAnchor = EdgeAnchor.NONE,
            panel = MenuBounds(panelX, panelY, wheelSpan, wheelSpan),
            petCenterInPanel = Slot(localCx, localCy),
            slotsInPanel = slots,
            buttonSize = wheelBtn,
            wheelRadius = wheelRadius,
            gap = gap,
            capsulePadding = 0
        )
    }

    // Choose vertical edge bar when closer to left/right (tie-break to vertical in portrait).
    val useVertical = when {
        nearXEdge && !nearYEdge -> true
        nearYEdge && !nearXEdge -> false
        minXClear < minYClear -> true
        minYClear < minXClear -> false
        else -> areaH >= areaW
    }

    val edgeGap = max(2, (gap * 0.7f).roundToInt())
    val dockClearance = max(edgeGap, (gap * 1.3f).roundToInt())

    if (useVertical) {
        val anchor = if (leftClear <= rightClear) EdgeAnchor.LEFT else EdgeAnchor.RIGHT
        val itemGap = max(2, edgeGap)
        val maxBtnForHeight = ((availH - capsulePadding * 2 - itemGap * max(0, count - 1)) / count)
        val maxBtnForWidth = ((availW - capsulePadding * 2) / 2).coerceAtLeast(16)
        val btn = min(edgeButtonSize, min(maxBtnForHeight, maxBtnForWidth)).coerceAtLeast(12)
        val effectiveGap = min(itemGap, max(1, (availH - capsulePadding * 2 - btn * count) / max(1, count - 1)))
        val pillW = (btn + capsulePadding * 2).coerceAtMost(availW)
        val pillH = (count * btn + max(0, count - 1) * effectiveGap + capsulePadding * 2).coerceAtMost(availH)

        val rightBesidePetX = pet.x + petSize + dockClearance
        val leftBesidePetX = pet.x - pillW - dockClearance
        val rawX = if (anchor == EdgeAnchor.LEFT) {
            if (pet.x - safePad >= pillW + dockClearance) leftBesidePetX else rightBesidePetX
        } else {
            if (areaW - safePad - (pet.x + petSize) >= pillW + dockClearance) rightBesidePetX else leftBesidePetX
        }
        val panelX = rawX.coerceIn(safePad, max(safePad, areaW - safePad - pillW))
        val panelY = (cy - pillH / 2).coerceIn(safePad, max(safePad, areaH - safePad - pillH))
        val startY = ((pillH - (count * btn + max(0, count - 1) * effectiveGap)) / 2).coerceAtLeast(0)
        val itemX = ((pillW - btn) / 2).coerceAtLeast(0)
        val slots = List(count) { i ->
            Slot(itemX, startY + i * (btn + effectiveGap))
        }
        return AdaptiveMenuLayout(
            mode = AdaptiveMode.VERTICAL_EDGE,
            edgeAnchor = anchor,
            panel = MenuBounds(panelX, panelY, pillW, pillH),
            petCenterInPanel = Slot(cx - panelX, cy - panelY),
            slotsInPanel = slots,
            buttonSize = btn,
            wheelRadius = 0,
            gap = effectiveGap,
            capsulePadding = capsulePadding
        )
    } else {
        val anchor = if (topClear <= bottomClear) EdgeAnchor.TOP else EdgeAnchor.BOTTOM
        val itemGap = max(2, edgeGap)
        val maxBtnForWidth = ((availW - capsulePadding * 2 - itemGap * max(0, count - 1)) / count)
        val maxBtnForHeight = ((availH - capsulePadding * 2) / 2).coerceAtLeast(16)
        val btn = min(edgeButtonSize, min(maxBtnForWidth, maxBtnForHeight)).coerceAtLeast(12)
        val effectiveGap = min(itemGap, max(1, (availW - capsulePadding * 2 - btn * count) / max(1, count - 1)))
        val pillW = (count * btn + max(0, count - 1) * effectiveGap + capsulePadding * 2).coerceAtMost(availW)
        val pillH = (btn + capsulePadding * 2).coerceAtMost(availH)

        val abovePetY = pet.y - pillH - dockClearance
        val belowPetY = pet.y + petSize + dockClearance
        val rawY = if (anchor == EdgeAnchor.TOP) {
            if (pet.y - safePad >= pillH + dockClearance) abovePetY else belowPetY
        } else {
            if (areaH - safePad - (pet.y + petSize) >= pillH + dockClearance) belowPetY else abovePetY
        }
        val panelX = (cx - pillW / 2).coerceIn(safePad, max(safePad, areaW - safePad - pillW))
        val panelY = rawY.coerceIn(safePad, max(safePad, areaH - safePad - pillH))
        val startX = ((pillW - (count * btn + max(0, count - 1) * effectiveGap)) / 2).coerceAtLeast(0)
        val itemY = ((pillH - btn) / 2).coerceAtLeast(0)
        val slots = List(count) { i ->
            Slot(startX + i * (btn + effectiveGap), itemY)
        }
        return AdaptiveMenuLayout(
            mode = AdaptiveMode.HORIZONTAL_EDGE,
            edgeAnchor = anchor,
            panel = MenuBounds(panelX, panelY, pillW, pillH),
            petCenterInPanel = Slot(cx - panelX, cy - panelY),
            slotsInPanel = slots,
            buttonSize = btn,
            wheelRadius = 0,
            gap = effectiveGap,
            capsulePadding = capsulePadding
        )
    }
}

/**
 * Resolves tap or swipe pointer coordinates in menu-local space into an item index, or -1 if
 * inside the cancel zone (pet center on the wheel, or outside swipe tolerance).
 */
internal fun hitTestAdaptiveMenu(
    layout: AdaptiveMenuLayout,
    localX: Float,
    localY: Float
): Int {
    if (layout.slotsInPanel.isEmpty() || layout.buttonSize <= 0) return -1
    val btn = layout.buttonSize.toFloat()
    val directRadius = btn * 0.62f
    var bestDirect = -1
    var bestDirectDist = Float.MAX_VALUE
    layout.slotsInPanel.forEachIndexed { idx, slot ->
        val sx = slot.x + btn / 2f
        val sy = slot.y + btn / 2f
        val d = hypot(localX - sx, localY - sy)
        if (d <= directRadius && d < bestDirectDist) {
            bestDirectDist = d
            bestDirect = idx
        }
    }
    if (bestDirect >= 0) return bestDirect

    return when (layout.mode) {
        AdaptiveMode.WHEEL -> {
            val dx = localX - layout.petCenterInPanel.x
            val dy = localY - layout.petCenterInPanel.y
            val dist = hypot(dx, dy)
            val innerCancel = (layout.wheelRadius - btn * 0.62f).coerceAtLeast(btn * 0.45f)
            val outerCancel = layout.wheelRadius + btn * 1.15f
            if (dist < innerCancel || dist > outerCancel) return -1
            val touchAngle = atan2(dy.toDouble(), dx.toDouble())
            layout.slotsInPanel.indices.minByOrNull { i ->
                val sx = layout.slotsInPanel[i].x + btn / 2.0 - layout.petCenterInPanel.x
                val sy = layout.slotsInPanel[i].y + btn / 2.0 - layout.petCenterInPanel.y
                val slotAngle = atan2(sy, sx)
                abs(atan2(sin(touchAngle - slotAngle), cos(touchAngle - slotAngle)))
            } ?: -1
        }
        AdaptiveMode.VERTICAL_EDGE -> {
            val maxPerp = layout.panel.width * 1.45f
            val cx = layout.panel.width / 2f
            if (abs(localX - cx) > maxPerp || localY < -btn * 0.5f || localY > layout.panel.height + btn * 0.5f) {
                return -1
            }
            layout.slotsInPanel.indices.minByOrNull { i ->
                abs(localY - (layout.slotsInPanel[i].y + btn / 2f))
            } ?: -1
        }
        AdaptiveMode.HORIZONTAL_EDGE -> {
            val maxPerp = layout.panel.height * 1.45f
            val cy = layout.panel.height / 2f
            if (abs(localY - cy) > maxPerp || localX < -btn * 0.5f || localX > layout.panel.width + btn * 0.5f) {
                return -1
            }
            layout.slotsInPanel.indices.minByOrNull { i ->
                abs(localX - (layout.slotsInPanel[i].x + btn / 2f))
            } ?: -1
        }
    }
}

/** Places each button near its ideal layout point while avoiding the pet and previously placed buttons. */
internal fun menuSlots(
    width: Int,
    height: Int,
    pet: Slot,
    petSize: Int,
    size: Int,
    gap: Int,
    count: Int,
    layout: String,
    position: String
): List<Slot> {
    if (width < size || height < size || count <= 0) return emptyList()
    val maxX = width - size
    val maxY = height - size
    val cx = pet.x + petSize / 2
    val cy = pet.y + petSize / 2
    val step = size + gap
    val above = when (position) {
        "Above" -> true
        "Below" -> false
        else -> cy > height / 2
    }
    val sign = if (above) -1 else 1
    val minRadius = (petSize + size) * .60 + gap
    val radialRadius = max(minRadius, step * count / (2 * PI) + step * .34)
    val arcSpan = if (count > 6) PI * 1.08 else PI * .86
    val arcRadius = max(minRadius, step * max(1, count - 1) / arcSpan + step * .15)
    val result = mutableListOf<Slot>()

    fun overlaps(a: Slot, b: Slot, w: Int) =
        a.x < b.x + w + gap && a.x + size + gap > b.x && a.y < b.y + w + gap && a.y + size + gap > b.y

    fun fits(p: Slot) =
        p.x in 0..maxX && p.y in 0..maxY && !overlaps(p, pet, petSize) && result.none { overlaps(p, it, size) }

    val gridStep = max(1, size / 4)
    val xs = ((0..maxX step gridStep).toList() + maxX).distinct()
    val ys = ((0..maxY step gridStep).toList() + maxY).distinct()

    // Precompute block origin for Grid and Dock so the whole block shifts cleanly away from screen edges.
    val cols = when (layout) {
        "Dock" -> min(count, max(1, (width + gap) / step))
        "Grid" -> min(count, max(1, min(if (count > 6) 4 else 3, (width + gap) / step)))
        else -> 1
    }
    val rows = (count + cols - 1) / cols
    val blockW = (cols - 1) * step + size
    val blockH = (rows - 1) * step + size
    val blockLeft = (cx - blockW / 2).coerceIn(0, max(0, width - blockW))
    val blockTopAbove = cy - (petSize / 2 + gap + blockH)
    val blockTopBelow = cy + (petSize / 2 + gap)
    val useAbove = when {
        position == "Above" -> true
        position == "Below" -> false
        above && blockTopAbove >= 0 -> true
        !above && blockTopBelow + blockH <= height -> false
        else -> blockTopAbove >= height - (blockTopBelow + blockH)
    }
    val blockTop = (if (useAbove) blockTopAbove else blockTopBelow).coerceIn(0, max(0, height - blockH))

    // Use open-sector concentric arcs when Radial is near an edge/corner or pinned Above/Below so buttons never scatter.
    val radialNeedsFan = layout == "Radial" && (
        position != "Auto" ||
            cx - radialRadius - size / 2 < 0 ||
            cx + radialRadius + size / 2 > width ||
            cy - radialRadius - size / 2 < 0 ||
            cy + radialRadius + size / 2 > height
        )
    if (radialNeedsFan) {
        val startAngle = atan2((cy - height / 2.0) / height.coerceAtLeast(1), (cx - width / 2.0) / width.coerceAtLeast(1))
        val preferSide = position == "Above" || position == "Below"
        fun collectFan(enforceSide: Boolean) {
            var ring = 0
            while (result.size < count && ring < 8) {
                val r = minRadius + ring * step
                val ringSlots = mutableListOf<Slot>()
                val stagger = if (ring % 2 == 1) PI / 72 else 0.0
                for (k in 0 until 72) {
                    val angle = startAngle + stagger + 2 * PI * k / 72
                    if (enforceSide) {
                        val s = sin(angle)
                        if (position == "Above" && s > 0.15) continue
                        if (position == "Below" && s < -0.15) continue
                    }
                    val candidate = Slot(
                        (cx + cos(angle) * r - size / 2).roundToInt(),
                        (cy + sin(angle) * r - size / 2).roundToInt()
                    )
                    if (fits(candidate) && ringSlots.none { overlaps(candidate, it, size) }) {
                        ringSlots += candidate
                    }
                }
                val remaining = count - result.size
                if (ringSlots.isNotEmpty()) {
                    if (remaining >= ringSlots.size) {
                        result += ringSlots
                    } else {
                        for (i in 0 until remaining) {
                            val idx = ((i + 0.5) * ringSlots.size / remaining).toInt().coerceIn(0, ringSlots.size - 1)
                            result += ringSlots[idx]
                        }
                    }
                }
                ring++
            }
        }
        collectFan(preferSide)
        if (preferSide && result.size < count) collectFan(false)
        if (result.size < count) {
            val anchorX = cx.coerceIn(0, maxX)
            val anchorY = cy.coerceIn(0, maxY)
            repeat(count - result.size) {
                val extra = ys.asSequence().flatMap { y -> xs.asSequence().map { x -> Slot(x, y) } }
                    .filter(::fits)
                    .minByOrNull { p ->
                        val dx = (p.x + size / 2 - anchorX).toLong()
                        val dy = (p.y + size / 2 - anchorY).toLong()
                        dx * dx + dy * dy
                    }
                if (extra != null) result += extra
            }
        }
        return result
    }

    // Bias arc orientation toward open space when near left/right edge.
    val anchorX = if (layout == "Arc") {
        val margin = (size + gap).coerceAtMost(width / 3)
        cx.coerceIn(margin, max(margin, width - margin))
    } else cx
    val arcCenterAngle = when {
        layout != "Arc" -> 0.0
        cx < size -> if (above) -PI * .32 else PI * .32
        cx > width - size -> if (above) -PI * .68 else PI * .68
        else -> if (above) -PI * .5 else PI * .5
    }

    repeat(count) { i ->
        val desired = when (layout) {
            "Grid", "Dock" -> Slot(
                blockLeft + (i % cols) * step,
                blockTop + (i / cols) * step
            )
            "Arc" -> {
                val t = if (count == 1) 0.0 else (i.toDouble() / (count - 1) - 0.5)
                val angle = arcCenterAngle + t * arcSpan * (if (above) 1.0 else -1.0)
                Slot(
                    (anchorX + cos(angle) * arcRadius - size / 2).roundToInt(),
                    (cy + sin(angle) * arcRadius - size / 2).roundToInt()
                )
            }
            else -> {
                val angle = -PI / 2 + 2 * PI * i / count
                Slot(
                    (cx + cos(angle) * radialRadius - size / 2).roundToInt(),
                    (cy + sin(angle) * radialRadius - size / 2).roundToInt()
                )
            }
        }

        val ideal = Slot(desired.x.coerceIn(0, maxX), desired.y.coerceIn(0, maxY))
        val selected = when {
            fits(ideal) -> ideal
            layout == "Radial" -> {
                val angle = -PI / 2 + 2 * PI * i / count
                val outer = Slot(
                    (cx + cos(angle) * (radialRadius + step) - size / 2).roundToInt().coerceIn(0, maxX),
                    (cy + sin(angle) * (radialRadius + step) - size / 2).roundToInt().coerceIn(0, maxY)
                )
                if (fits(outer)) outer else null
            }
            else -> null
        } ?: ys.asSequence().flatMap { y -> xs.asSequence().map { x -> Slot(x, y) } }
            .filter(::fits)
            .minByOrNull { p ->
                val dx = (p.x - ideal.x).toLong()
                val dy = (p.y - ideal.y).toLong()
                val px = (p.x + size / 2 - cx).toLong()
                val py = (p.y + size / 2 - cy).toLong()
                dx * dx + dy * dy + (px * px + py * py) / 4
            }
        if (selected != null) result += selected
    }
    return result
}
