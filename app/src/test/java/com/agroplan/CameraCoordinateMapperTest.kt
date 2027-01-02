package com.agroplan

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraCoordinateMapperTest {
    @Test
    fun mapsExifRotatedCoordinatesBackToOriginalPixelsWithoutRtlMirroring() {
        assertPoint(0.2f, 0.3f, 0.2f, 0.3f, 0)
        assertPoint(0.7f, 0.2f, 0.2f, 0.3f, 90)
        assertPoint(0.8f, 0.7f, 0.2f, 0.3f, 180)
        assertPoint(0.3f, 0.8f, 0.2f, 0.3f, 270)
        assertPoint(0.2f, 0.3f, 0.2f, 0.3f, 360)
        assertEquals(
            CameraCoordinateMapper.toSource(0.2f, 0.3f, 0, isRtl = false),
            CameraCoordinateMapper.toSource(0.2f, 0.3f, 0, isRtl = true)
        )
    }

    @Test
    fun mapsBoundingBoxesThroughExifRotationWithoutRtlMirroring() {
        val displayBox = NormalizedImageRect(0.6f, 0.1f, 0.8f, 0.4f)

        val ltr = CameraCoordinateMapper.toSourceRect(displayBox, 90, isRtl = false)
        val rtl = CameraCoordinateMapper.toSourceRect(displayBox, 90, isRtl = true)

        assertEquals(0.1f, ltr.left, 0.0001f)
        assertEquals(0.2f, ltr.top, 0.0001f)
        assertEquals(0.4f, ltr.right, 0.0001f)
        assertEquals(0.4f, ltr.bottom, 0.0001f)
        assertEquals(ltr, rtl)
    }

    private fun assertPoint(x: Float, y: Float, expectedX: Float, expectedY: Float, rotation: Int) {
        val point = CameraCoordinateMapper.toSource(x, y, rotation)
        assertEquals(expectedX, point.x, 0.0001f)
        assertEquals(expectedY, point.y, 0.0001f)
    }
}
