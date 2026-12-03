package com.studyontv.tv

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SoundEffectsTest {
    @Test
    fun synthesizesDistinctValidWaveformsForFeedbackKinds() {
        val right = SoundEffects.synthesize("right")
        val streak = SoundEffects.synthesize("streak")
        val wrong = SoundEffects.synthesize("wrong")

        assertNotNull(right)
        assertNotNull(streak)
        assertNotNull(wrong)
        assertNull(SoundEffects.synthesize("unknown"))

        assertTrue(right!!.size > SoundEffects.SAMPLE_RATE / 5)
        assertTrue(streak!!.size > right.size)
        assertTrue(wrong!!.size > SoundEffects.SAMPLE_RATE / 5)

        for (samples in listOf(right, streak, wrong)) {
            val peak = samples.maxOf { abs(it.toInt()) }
            assertTrue("Expected audible waveform, got peak=$peak", peak > 3000)
            assertTrue("Expected zero clipping at tail", abs(samples.last().toInt()) < 300)
        }
    }
}
