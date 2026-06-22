package com.example.translationapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportedFlowTest {
    @Test
    fun supportedFlowHasExpectedDirections() {
        assertEquals(SupportedFlow.EN_TO_VI, SupportedFlow.from(Lang.EN, Lang.VI))
        assertEquals(SupportedFlow.VI_TO_EN, SupportedFlow.from(Lang.VI, Lang.EN))
        assertEquals(SupportedFlow.VI_TO_ZH, SupportedFlow.from(Lang.VI, Lang.ZH))
        assertEquals(SupportedFlow.ZH_TO_VI, SupportedFlow.from(Lang.ZH, Lang.VI))
        assertNull(SupportedFlow.from(Lang.EN, Lang.ZH))
    }

    @Test
    fun targetListFollowsSupportedFlows() {
        assertEquals(listOf(Lang.VI), SupportedFlow.targetsFor(Lang.EN))
        assertEquals(listOf(Lang.EN, Lang.ZH), SupportedFlow.targetsFor(Lang.VI))
        assertEquals(listOf(Lang.VI), SupportedFlow.targetsFor(Lang.ZH))
    }

    @Test
    fun placeholderFlagsAreExplicit() {
        assertFalse(SupportedFlow.EN_TO_VI.usesPlaceholderAsr)
        assertFalse(SupportedFlow.EN_TO_VI.usesPlaceholderMt)
        assertFalse(SupportedFlow.VI_TO_EN.usesPlaceholderAsr)
        assertFalse(SupportedFlow.VI_TO_EN.usesPlaceholderMt)
        assertFalse(SupportedFlow.VI_TO_ZH.usesPlaceholderAsr)
        assertFalse(SupportedFlow.VI_TO_ZH.usesPlaceholderMt)
        assertFalse(SupportedFlow.ZH_TO_VI.usesPlaceholderAsr)
        assertFalse(SupportedFlow.ZH_TO_VI.usesPlaceholderMt)
    }

    // Simulate MainActivity model load checking logic to verify if swapping triggers loading screen
    @Test
    fun testSwappingWarmUpLogic() {
        val loadedAsr = mutableSetOf<Lang>()
        val loadedMt = mutableSetOf<Pair<Lang, Lang>>()
        val loadedTts = mutableSetOf<Lang>()
        val loadedVad = mutableSetOf<Lang>()

        // Helper mock functions matching MainActivity
        fun isAsrLoaded(lang: Lang) = loadedAsr.contains(lang)
        fun isMtWarmedUp(src: Lang, tgt: Lang): Boolean {
            val flow = SupportedFlow.from(src, tgt) ?: return false
            return when (flow) {
                SupportedFlow.VI_TO_ZH -> loadedMt.contains(Lang.VI to Lang.EN) && loadedMt.contains(Lang.EN to Lang.ZH)
                SupportedFlow.ZH_TO_VI -> loadedMt.contains(Lang.ZH to Lang.EN) && loadedMt.contains(Lang.EN to Lang.VI)
                else -> loadedMt.contains(src to tgt)
            }
        }
        fun isTtsWarmedUp(lang: Lang) = loadedTts.contains(lang)
        fun isVadWarmedUp(lang: Lang) = loadedVad.contains(lang)

        fun canTtsWarmUp(lang: Lang) = true
        fun shouldSynthesizeTts(flow: SupportedFlow): Boolean {
            return canTtsWarmUp(flow.tgt)
        }

        fun hasVad(lang: Lang) = lang == Lang.VI // NamoTurnDetector only for VI

        // Simulate loadModelsForFlow check
        fun checkLoaded(targetFlow: SupportedFlow): Boolean {
            val src = targetFlow.src
            val tgt = targetFlow.tgt
            val reversedFlow = targetFlow.reversed()

            var srcTotal = 0
            var srcLoaded = 0
            if (!targetFlow.usesPlaceholderAsr) {
                srcTotal++
                if (isAsrLoaded(src)) srcLoaded++
            }
            if (!reversedFlow.usesPlaceholderMt) {
                srcTotal++
                if (isMtWarmedUp(tgt, src)) srcLoaded++
            }
            if (shouldSynthesizeTts(reversedFlow)) {
                srcTotal++
                if (isTtsWarmedUp(src)) srcLoaded++
            }
            if (hasVad(src)) {
                srcTotal++
                if (isVadWarmedUp(src)) srcLoaded++
            }

            var tgtTotal = 0
            var tgtLoaded = 0
            if (!reversedFlow.usesPlaceholderAsr) {
                tgtTotal++
                if (isAsrLoaded(tgt)) tgtLoaded++
            }
            if (!targetFlow.usesPlaceholderMt) {
                tgtTotal++
                if (isMtWarmedUp(src, tgt)) tgtLoaded++
            }
            if (shouldSynthesizeTts(targetFlow)) {
                tgtTotal++
                if (isTtsWarmedUp(tgt)) tgtLoaded++
            }
            if (hasVad(tgt)) {
                tgtTotal++
                if (isVadWarmedUp(tgt)) tgtLoaded++
            }

            return srcLoaded == srcTotal && tgtLoaded == tgtTotal
        }

        // 1. Initial startup loading VI_TO_EN
        loadedAsr.add(Lang.VI)
        loadedAsr.add(Lang.EN)
        loadedMt.add(Lang.VI to Lang.EN)
        loadedMt.add(Lang.EN to Lang.VI)
        loadedTts.add(Lang.VI)
        loadedTts.add(Lang.EN)
        loadedVad.add(Lang.VI)

        assertTrue(checkLoaded(SupportedFlow.VI_TO_EN))

        // 2. User chooses ZH (flow becomes VI_TO_ZH)
        assertFalse(checkLoaded(SupportedFlow.VI_TO_ZH))

        // Simulate the loading process of VI_TO_ZH
        // Loads ASR ZH, MT ZH->VI, MT VI->ZH, TTS ZH
        loadedAsr.add(Lang.ZH)
        // MT ZH->VI warms up ZH->EN and EN->VI
        loadedMt.add(Lang.ZH to Lang.EN)
        loadedMt.add(Lang.EN to Lang.VI)
        // MT VI->ZH warms up VI->EN and EN->ZH
        loadedMt.add(Lang.VI to Lang.EN)
        loadedMt.add(Lang.EN to Lang.ZH)
        loadedTts.add(Lang.ZH)

        // Now VI_TO_ZH should be loaded
        assertTrue(checkLoaded(SupportedFlow.VI_TO_ZH))

        // 3. Swap to ZH_TO_VI
        // Should return early (loaded == total)
        assertTrue(checkLoaded(SupportedFlow.ZH_TO_VI))
    }
}

