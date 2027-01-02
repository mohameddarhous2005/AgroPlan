package com.agroplan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppTourTest {
    @Test
    fun tourMovesForwardBackwardAndSkipsToNextSection() {
        val steps = agroPlanTourSteps
        val start = TourProgress()

        assertEquals(1, start.next(steps.size).index)
        assertEquals(0, start.next(steps.size).back().index)
        assertEquals(1, start.skipSection(steps).index)
        assertEquals(2, TourProgress(1).skipSection(steps).index)
        assertTrue(TourProgress(steps.lastIndex).next(steps.size).finished)
    }
}
