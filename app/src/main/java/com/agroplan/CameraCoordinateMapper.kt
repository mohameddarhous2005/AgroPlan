package com.agroplan

data class NormalizedImagePoint(val x: Float, val y: Float)
data class NormalizedImageRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

object CameraCoordinateMapper {
    // Pixel coordinates are direction-independent; the Compose image space is forced LTR.
    fun toSource(
        x: Float,
        y: Float,
        exifRotationDegrees: Int,
        @Suppress("UNUSED_PARAMETER") isRtl: Boolean = false
    ): NormalizedImagePoint {
        val px = x.coerceIn(0f, 1f)
        val py = y.coerceIn(0f, 1f)
        return when (((exifRotationDegrees % 360) + 360) % 360) {
            90 -> NormalizedImagePoint(py, 1f - px)
            180 -> NormalizedImagePoint(1f - px, 1f - py)
            270 -> NormalizedImagePoint(1f - py, px)
            else -> NormalizedImagePoint(px, py)
        }
    }

    fun toSourceRect(
        rect: NormalizedImageRect,
        exifRotationDegrees: Int,
        isRtl: Boolean = false
    ): NormalizedImageRect {
        val points = listOf(
            toSource(rect.left, rect.top, exifRotationDegrees, isRtl),
            toSource(rect.right, rect.top, exifRotationDegrees, isRtl),
            toSource(rect.left, rect.bottom, exifRotationDegrees, isRtl),
            toSource(rect.right, rect.bottom, exifRotationDegrees, isRtl)
        )
        return NormalizedImageRect(
            left = points.minOf { it.x },
            top = points.minOf { it.y },
            right = points.maxOf { it.x },
            bottom = points.maxOf { it.y }
        )
    }
}
