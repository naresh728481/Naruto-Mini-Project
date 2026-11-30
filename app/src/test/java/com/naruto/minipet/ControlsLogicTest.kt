package com.naruto.minipet

import org.junit.Assert.assertEquals
import org.junit.Test

class ControlsLogicTest {
    @Test
    fun brightnessBoundsSupportStandardAndOemScales() {
        assertEquals(1 to 255, resolveBrightnessBounds(null, null, 128))
        assertEquals(1 to 2047, resolveBrightnessBounds(1, 2047, 1024))
        assertEquals(10 to 4095, resolveBrightnessBounds(10, 4095, 3000))
        // Adapts when ROM omits high max resource but current value exceeds 255
        assertEquals(1 to 2047, resolveBrightnessBounds(1, 255, 1200))
        assertEquals(1 to 4095, resolveBrightnessBounds(1, 255, 3500))
    }

    @Test
    fun brightnessPercentMapsAndClampsCleanly() {
        assertEquals(0, brightnessPercent(1, 1, 255))
        assertEquals(100, brightnessPercent(255, 1, 255))
        assertEquals(50, brightnessPercent(1024, 1, 2047))
        assertEquals(0, brightnessPercent(-5, 1, 255))
        assertEquals(100, brightnessPercent(5000, 1, 4095))
    }

    @Test
    fun cpuPercentFormatsSubOnePercentAndCapsAtHundred() {
        assertEquals(0 to "0%", formatCpuPercent(0L, 1000L, 8))
        // 32ms CPU over 1000ms wall on 8 cores = 0.4%
        assertEquals(1 to "0.4%", formatCpuPercent(32L, 1000L, 8))
        // 200ms CPU over 1000ms wall on 4 cores = 5.0%
        assertEquals(5 to "5.0%", formatCpuPercent(200L, 1000L, 4))
        assertEquals(25 to "25%", formatCpuPercent(2000L, 1000L, 8))
        assertEquals(100 to "100%", formatCpuPercent(10000L, 1000L, 4))
    }

    @Test
    fun ramSummaryComputesUsedTotalAndPercentage() {
        val gb = 1024L * 1024L * 1024L
        assertEquals(75 to "6.0/8.0 GB", formatRamSummary(2L * gb, 8L * gb))
        assertEquals(0 to "Unavailable", formatRamSummary(0L, 0L))
    }

    @Test
    fun beatTempoClampsPlaybackSpeedSafely() {
        assertEquals(1f, clampBeatTempo(null), 0.0001f)
        assertEquals(1f, clampBeatTempo(Float.NaN), 0.0001f)
        assertEquals(1f, clampBeatTempo(0f), 0.0001f)
        assertEquals(0.75f, clampBeatTempo(0.5f), 0.0001f)
        assertEquals(1.15f, clampBeatTempo(1.15f), 0.0001f)
        assertEquals(1.35f, clampBeatTempo(2.2f), 0.0001f)
    }

    @Test
    fun zipEntryClassificationFiltersNoiseAndDetectsDanceVsRoam() {
        assertEquals(null, CustomSheetStore.classifyZipEntry("__MACOSX/._idle.png"))
        assertEquals(null, CustomSheetStore.classifyZipEntry("folder/"))
        assertEquals(null, CustomSheetStore.classifyZipEntry("readme.txt"))
        assertEquals(null, CustomSheetStore.classifyZipEntry("sprites/.hidden.png"))
        assertEquals(SheetKind.DANCE to "custom/dance_strip.png", CustomSheetStore.classifyZipEntry("custom\\dance_strip.PNG"))
        assertEquals(SheetKind.ROAM to "custom/01_idle.png", CustomSheetStore.classifyZipEntry("custom/01_idle.png"))
    }

    @Test
    fun inferSpriteGridDetectsStripsGridsAndSingles() {
        assertEquals(6 to 1, CustomSheetStore.inferSpriteGrid(1200, 200))
        assertEquals(5 to 1, CustomSheetStore.inferSpriteGrid(1000, 200))
        assertEquals(3 to 2, CustomSheetStore.inferSpriteGrid(900, 600))
        assertEquals(1 to 1, CustomSheetStore.inferSpriteGrid(256, 256))
    }
}
