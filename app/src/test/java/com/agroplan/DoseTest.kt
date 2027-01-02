package com.agroplan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DoseTest {
    @Test
    fun calculatesLabelBasedBatchesPacksAndCost() {
        val result = dose(
            area = 1.0,
            tank = 200.0,
            water = 600.0,
            rate = 100.0,
            basis = "per100L",
            pack = 500.0,
            price = 100.0
        )

        assertEquals(600.0, result.total!!, 0.001)
        assertEquals(3.0, result.tanks!!, 0.001)
        assertEquals(200.0, result.perTank!!, 0.001)
        assertEquals(2, result.bottles)
        assertEquals(200.0, result.cost!!, 0.001)
    }

    @Test
    fun doesNotCalculateWithAnUnselectedOrUnknownLabelBasis() {
        val result = dose(
            area = 1.0,
            tank = 200.0,
            water = 600.0,
            rate = 100.0,
            basis = "",
            pack = 500.0,
            price = 100.0
        )

        assertNull(result.total)
        assertNull(result.perTank)
        assertNull(result.bottles)
        assertNull(result.cost)
    }
}
