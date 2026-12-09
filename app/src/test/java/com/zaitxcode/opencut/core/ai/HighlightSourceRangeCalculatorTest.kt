package com.zaitxcode.opencut.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HighlightSourceRangeCalculatorTest {
    @Test
    fun preservesA45SecondHighlightAtOneMinuteTwentySeconds() {
        val candidate = HighlightCandidate(
            id = "clip-1",
            startMs = 80_000L,
            endMs = 125_000L,
            score = 85,
            transcript = "A sample transcript.",
            reasons = listOf("Strong opening"),
        )

        val range = HighlightSourceRangeCalculator.calculate(candidate, 300_000L)

        assertEquals(80_000_000L, range.startUs)
        assertEquals(45_000_000L, range.durationUs)
        assertEquals(125_000_000L, range.endUs)
    }

    @Test
    fun clipsCandidateAtAnalyzedDuration() {
        val candidate = HighlightCandidate(
            id = "clip-2",
            startMs = 270_000L,
            endMs = 330_000L,
            score = 70,
            transcript = "A sample transcript.",
            reasons = emptyList(),
        )

        val range = HighlightSourceRangeCalculator.calculate(candidate, 300_000L)

        assertEquals(270_000_000L, range.startUs)
        assertEquals(30_000_000L, range.durationUs)
    }

    @Test
    fun rejectsOnlyWhenTheActualValidatedRangeIsTooShort() {
        val candidate = HighlightCandidate(
            id = "clip-3",
            startMs = 1_000L,
            endMs = 1_050L,
            score = 50,
            transcript = "Short.",
            reasons = emptyList(),
        )

        assertThrows(IllegalArgumentException::class.java) {
            HighlightSourceRangeCalculator.calculate(candidate, 300_000L)
        }
    }
}
