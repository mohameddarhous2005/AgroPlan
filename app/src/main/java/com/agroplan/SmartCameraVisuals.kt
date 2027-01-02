package com.agroplan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.max
import kotlin.math.min
import java.io.File

@Composable
fun CameraPhotoPreview(
    bitmap: Bitmap,
    focusPoint: NormalizedImagePoint?,
    onFocusPoint: (NormalizedImagePoint) -> Unit
) {
    androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(
            Modifier.fillMaxWidth()
                .aspectRatio(bitmap.width.toFloat() / bitmap.height.toFloat())
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black)
        ) {
            Image(
                bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize().pointerInput(bitmap) {
                    detectTapGestures { point ->
                        onFocusPoint(
                            NormalizedImagePoint(
                                (point.x / size.width).coerceIn(0f, 1f),
                                (point.y / size.height).coerceIn(0f, 1f)
                            )
                        )
                    }
                },
                contentScale = androidx.compose.ui.layout.ContentScale.Fit
            )
            focusPoint?.let { point ->
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(
                        Color(0xFF63D471),
                        radius = 18.dp.toPx(),
                        center = androidx.compose.ui.geometry.Offset(point.x * size.width, point.y * size.height),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }
        }
    }
}

@Composable
fun FindingImageOverlay(
    bitmap: Bitmap,
    findings: List<DiagnosisFinding>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onToggleVisibility: (Int) -> Unit = {},
    onTapArea: ((NormalizedImagePoint) -> Unit)? = null
) {
    val hiddenFindings = remember(findings) { mutableStateListOf<Int>() }
    var zoomIndex by remember(findings) { mutableIntStateOf(-1) }
    val zoomFinding = findings.getOrNull(zoomIndex)
    androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(
            Modifier.fillMaxWidth()
                .aspectRatio(bitmap.width.toFloat() / bitmap.height.toFloat())
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black)
        ) {
            Image(
                bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize()
                    .graphicsLayer {
                        val x = zoomFinding?.x
                        val y = zoomFinding?.y
                        scaleX = if (x != null && y != null) 1.8f else 1f
                        scaleY = scaleX
                        if (x != null && y != null) transformOrigin = TransformOrigin(x, y)
                    }
                    .pointerInput(bitmap, onTapArea) {
                        detectTapGestures { point ->
                            onTapArea?.invoke(
                                NormalizedImagePoint(
                                    (point.x / size.width).coerceIn(0f, 1f),
                                    (point.y / size.height).coerceIn(0f, 1f)
                                )
                            )
                        }
                    },
                contentScale = androidx.compose.ui.layout.ContentScale.Fit
            )
            Canvas(Modifier.fillMaxSize()) {
                findings.forEachIndexed { index, finding ->
                    if (!finding.category.isHazard || index in hiddenFindings) return@forEachIndexed
                    val x = finding.x ?: return@forEachIndexed
                    val y = finding.y ?: return@forEachIndexed
                    val center = androidx.compose.ui.geometry.Offset(x * size.width, y * size.height)
                    val radius = 18.dp.toPx()
                    val color = if (finding.confirmed) Color(0xFFE53935) else Color(0xFFFFC107)
                    val dash = if (finding.confirmed) null else PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))
                    drawCircle(
                        color = color,
                        radius = radius,
                        center = center,
                        style = Stroke(width = 2.dp.toPx(), pathEffect = dash)
                    )
                    val right = x < 0.66f
                    val labelWidth = 116.dp.toPx()
                    val labelX = if (right) center.x + radius + 8.dp.toPx()
                    else center.x - radius - labelWidth - 8.dp.toPx()
                    val labelY = (center.y + radius + 14.dp.toPx())
                        .coerceIn(18.dp.toPx(), size.height - 18.dp.toPx())
                    val end = androidx.compose.ui.geometry.Offset(
                        if (right) labelX else labelX + labelWidth,
                        labelY
                    )
                    drawLine(color, center, end, 1.5.dp.toPx(), cap = StrokeCap.Round)
                    val direction = if (right) -1f else 1f
                    drawLine(color, end, end + androidx.compose.ui.geometry.Offset(6.dp.toPx() * direction, -4.dp.toPx()), 1.5.dp.toPx())
                    drawLine(color, end, end + androidx.compose.ui.geometry.Offset(6.dp.toPx() * direction, 4.dp.toPx()), 1.5.dp.toPx())
                }
            }
            findings.forEachIndexed { index, finding ->
                if (!finding.category.isHazard || index in hiddenFindings) return@forEachIndexed
                val x = finding.x ?: return@forEachIndexed
                val y = finding.y ?: return@forEachIndexed
                val right = x < 0.66f
                val labelX = if (right) maxWidth * x + 24.dp else maxWidth * x - 140.dp
                val labelY = (maxHeight * y + 18.dp).coerceIn(0.dp, maxHeight - 28.dp)
                Surface(
                    modifier = Modifier.offset(labelX.coerceIn(0.dp, maxWidth - 116.dp), labelY),
                    shape = RoundedCornerShape(6.dp),
                    color = Color.Black.copy(alpha = 0.72f)
                ) {
                    Text(
                        finding.label,
                        modifier = Modifier.size(width = 116.dp, height = 28.dp),
                        color = Color.White,
                        style = androidx.compose.material3.MaterialTheme.typography.labelLarge.copy(fontFamily = AgroReadexPro),
                        maxLines = 1
                    )
                }
                Box(
                    modifier = Modifier.offset(maxWidth * x - 24.dp, maxHeight * y - 24.dp)
                        .size(48.dp)
                        .pointerInput(index, findings) {
                            detectTapGestures(
                                onTap = { onSelect(index); zoomIndex = index },
                                onLongPress = {
                                    if (index in hiddenFindings) hiddenFindings.remove(index)
                                    else hiddenFindings.add(index)
                                    onToggleVisibility(index)
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                            modifier = Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp),
                        shape = CircleShape,
                        color = if (finding.confirmed) Color(0xFFE53935) else Color(0xFFFFC107)
                    ) {
                        Text(
                            "${index + 1}",
                                modifier = Modifier.size(20.dp),
                            color = Color.Black,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CameraAnalysisDialog(
    bitmap: Bitmap,
    animationsEnabled: Boolean,
    visualEffectsEnabled: Boolean
) {
    val transition = rememberInfiniteTransition(label = "camera-analysis")
    val progress by if (animationsEnabled && visualEffectsEnabled) {
        transition.animateFloat(
            initialValue = -0.4f,
            targetValue = 1.4f,
            animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
            label = "camera-shimmer"
        )
    } else androidx.compose.runtime.rememberUpdatedState(0.5f)
    var statusIndex by remember { mutableIntStateOf(0) }
    val statuses = listOf("بفحص الصورة...", "بدور على علامات واضحة...", "بجهز النتيجة الآمنة...")
    androidx.compose.runtime.LaunchedEffect(animationsEnabled) {
        if (animationsEnabled && visualEffectsEnabled) {
            while (true) {
                kotlinx.coroutines.delay(1400)
                statusIndex = (statusIndex + 1) % statuses.size
            }
        } else statusIndex = 0
    }
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Image(
                bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize().then(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && visualEffectsEnabled) Modifier.blur(18.dp)
                    else Modifier
                ),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit
            )
            if (animationsEnabled) {
                Canvas(Modifier.fillMaxSize()) {
                    val x = progress * size.width
                    drawRect(
                        Brush.linearGradient(
                            colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.22f), Color.Transparent),
                            start = androidx.compose.ui.geometry.Offset(x - size.width * 0.3f, 0f),
                            end = androidx.compose.ui.geometry.Offset(x + size.width * 0.3f, size.height)
                        )
                    )
                }
            }
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                color = Color.Black.copy(alpha = 0.76f)
            ) {
                Text(
                    statuses[statusIndex],
                    modifier = Modifier.background(Color.Transparent).fillMaxWidth(),
                    color = Color.White,
                    style = androidx.compose.material3.MaterialTheme.typography.headlineSmall.copy(fontFamily = AgroReadexPro)
                )
            }
        }
    }
}

fun cropFindingRegion(bitmap: Bitmap, finding: DiagnosisFinding): Bitmap? {
    val x = finding.x ?: return null
    val y = finding.y ?: return null
    val box = finding.boundingBox
    val crop = if (box != null) {
        pixelRect(bitmap.width, bitmap.height, box) ?: return null
    } else {
        val side = max(1, min(bitmap.width, bitmap.height) / 4)
        val centerX = (x.coerceIn(0f, 1f) * bitmap.width).toInt()
        val centerY = (y.coerceIn(0f, 1f) * bitmap.height).toInt()
        val left = (centerX - side / 2).coerceIn(0, bitmap.width - side)
        val top = (centerY - side / 2).coerceIn(0, bitmap.height - side)
        Rect(left, top, left + side, top + side)
    }
    return Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width(), crop.height())
}

fun cropFindingRegionFromFile(path: String, finding: DiagnosisFinding): Bitmap? {
    val x = finding.x ?: return null
    val y = finding.y ?: return null
    val file = File(path)
    if (!file.isFile) return null
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val exif = ExifInterface(path)
        val rotation = exif.rotationDegrees
        val rect = finding.boundingBox?.let {
            val sourceBox = CameraCoordinateMapper.toSourceRect(it, rotation)
            pixelRect(bounds.outWidth, bounds.outHeight, sourceBox)
        } ?: run {
            val sourcePoint = CameraCoordinateMapper.toSource(x, y, rotation)
            val side = min(bounds.outWidth, bounds.outHeight) / 4
            if (side <= 0) return null
            val centerX = (sourcePoint.x * bounds.outWidth).toInt()
            val centerY = (sourcePoint.y * bounds.outHeight).toInt()
            val left = (centerX - side / 2).coerceIn(0, bounds.outWidth - side)
            val top = (centerY - side / 2).coerceIn(0, bounds.outHeight - side)
            Rect(left, top, left + side, top + side)
        }
        var sample = 1
        while (max(rect.width(), rect.height()) / sample > 640) sample *= 2
        val decoder = BitmapRegionDecoder.newInstance(path, false) ?: return null
        val cropped = try {
            decoder.decodeRegion(rect, BitmapFactory.Options().apply { inSampleSize = sample })
        } finally {
            decoder.recycle()
        } ?: return null
        val flipped = exif.isFlipped
        if (rotation == 0 && !flipped) cropped
        else {
            val matrix = Matrix().apply {
                if (flipped) postScale(-1f, 1f)
                if (rotation != 0) postRotate(rotation.toFloat())
            }
            Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height, matrix, true)
                .also { if (it !== cropped) cropped.recycle() }
        }
    } catch (_: Exception) {
        null
    }
}

private fun pixelRect(width: Int, height: Int, box: NormalizedImageRect): Rect? {
    if (width <= 0 || height <= 0) return null
    val left = (box.left.coerceIn(0f, 1f) * width).toInt()
    val top = (box.top.coerceIn(0f, 1f) * height).toInt()
    val right = (box.right.coerceIn(0f, 1f) * width).toInt()
    val bottom = (box.bottom.coerceIn(0f, 1f) * height).toInt()
    if (right <= left || bottom <= top) return null
    val padX = ((right - left) * 0.12f).toInt()
    val padY = ((bottom - top) * 0.12f).toInt()
    val paddedLeft = (left - padX).coerceAtLeast(0)
    val paddedTop = (top - padY).coerceAtLeast(0)
    val paddedRight = (right + padX).coerceAtMost(width)
    val paddedBottom = (bottom + padY).coerceAtMost(height)
    return Rect(paddedLeft, paddedTop, paddedRight, paddedBottom)
}
