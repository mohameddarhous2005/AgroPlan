package com.agroplan

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.util.Size
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

@Composable
fun CameraXCaptureDialog(
    outputFile: File,
    onCaptured: (File) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val previewView = remember(context) {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val analyzerExecutor: ExecutorService = remember { Executors.newSingleThreadExecutor() }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var extensions by remember { mutableStateOf<ExtensionsManager?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var lowLight by remember { mutableStateOf(false) }
    var sharpFrame by remember { mutableStateOf(false) }
    var captureBusy by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf("") }
    var outputMegapixels by remember { mutableFloatStateOf(0f) }

    DisposableEffect(analyzerExecutor) {
        onDispose { analyzerExecutor.shutdown() }
    }
    LaunchedEffect(context) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                provider = providerFuture.get()
            } catch (e: Exception) {
                cameraError = "تعذر تشغيل الكاميرا: ${e.localizedMessage ?: e.javaClass.simpleName}"
            }
        }, mainExecutor)
    }
    LaunchedEffect(provider) {
        val currentProvider = provider ?: return@LaunchedEffect
        val extensionsFuture = ExtensionsManager.getInstanceAsync(context, currentProvider)
        extensionsFuture.addListener({
            try {
                extensions = extensionsFuture.get()
            } catch (e: Exception) {
                cameraError = "سيتم استخدام الكاميرا بدون مؤثرات إضافية: ${e.localizedMessage ?: e.javaClass.simpleName}"
            }
        }, mainExecutor)
    }

    DisposableEffect(provider, extensions, lowLight, lifecycleOwner, previewView) {
        val currentProvider = provider
        if (currentProvider == null) {
            onDispose { }
        } else {
            val baseSelector = CameraSelector.DEFAULT_BACK_CAMERA
            val selectedSelector = chooseCaptureSelector(currentProvider, extensions, baseSelector, lowLight)
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val capture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setFlashMode(ImageCapture.FLASH_MODE_AUTO)
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                        .build()
                )
                .build()
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            var previousSample: IntArray? = null
            analysis.setAnalyzer(analyzerExecutor) { image ->
                val quality = inspectFrame(image, previousSample)
                previousSample = quality.sample
                image.close()
                mainExecutor.execute {
                    sharpFrame = quality.sharp && quality.steady
                    val nextLowLight = if (lowLight) quality.luma < 60f else quality.luma < 48f
                    if (nextLowLight != lowLight) lowLight = nextLowLight
                }
            }
            try {
                currentProvider.unbindAll()
                camera = currentProvider.bindToLifecycle(
                    lifecycleOwner,
                    selectedSelector,
                    preview,
                    capture,
                    analysis
                )
                imageCapture = capture
                val size = highestJpegSize(currentProvider, selectedSelector)
                outputMegapixels = if (size == null) 0f else size.width.toFloat() * size.height / 1_000_000f
                cameraError = ""
            } catch (e: Exception) {
                var extensionBound = false
                if (selectedSelector != baseSelector) {
                    try {
                        currentProvider.unbindAll()
                        camera = currentProvider.bindToLifecycle(lifecycleOwner, selectedSelector, preview, capture)
                        imageCapture = capture
                        val size = highestJpegSize(currentProvider, selectedSelector)
                        outputMegapixels = if (size == null) 0f else size.width.toFloat() * size.height / 1_000_000f
                        sharpFrame = true
                        cameraError = "تم تفعيل المؤثر المدعوم؛ تلميحات الإضاءة والحِدّة غير متاحة في هذا الوضع."
                        extensionBound = true
                    } catch (_: Exception) {
                        extensionBound = false
                    }
                }
                if (!extensionBound) {
                    try {
                        currentProvider.unbindAll()
                        camera = currentProvider.bindToLifecycle(lifecycleOwner, baseSelector, preview, capture, analysis)
                        imageCapture = capture
                        val size = highestJpegSize(currentProvider, baseSelector)
                        outputMegapixels = if (size == null) 0f else size.width.toFloat() * size.height / 1_000_000f
                        cameraError = if (selectedSelector != baseSelector) {
                            "تعذر تفعيل وضع HDR/الرؤية الليلية؛ تم استخدام أعلى دقة متاحة بدون المؤثر."
                        } else {
                            "تم إيقاف التحليل الحي للحفاظ على توافق الكاميرا."
                        }
                    } catch (_: Exception) {
                        try {
                            currentProvider.unbindAll()
                            camera = currentProvider.bindToLifecycle(lifecycleOwner, baseSelector, preview, capture)
                            imageCapture = capture
                            val size = highestJpegSize(currentProvider, baseSelector)
                            outputMegapixels = if (size == null) 0f else size.width.toFloat() * size.height / 1_000_000f
                            cameraError = "تم تشغيل المعاينة والتصوير بأعلى دقة؛ تعذر تشغيل تلميحات الإضاءة والحِدّة."
                            sharpFrame = true
                        } catch (fallbackError: Exception) {
                            cameraError = "تعذر بدء معاينة الكاميرا: ${fallbackError.localizedMessage ?: fallbackError.javaClass.simpleName}"
                        }
                    }
                }
            }
            onDispose {
                currentProvider.unbindAll()
                camera = null
                imageCapture = null
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize()
                    .pointerInput(camera) {
                        detectTransformGestures { _, _, zoom, _ ->
                            val state = camera?.cameraInfo?.zoomState?.value ?: return@detectTransformGestures
                            camera?.cameraControl?.setZoomRatio(
                                (state.zoomRatio * zoom).coerceIn(state.minZoomRatio, state.maxZoomRatio)
                            )
                        }
                    }
                    .pointerInput(camera, previewView) {
                        detectTapGestures { point ->
                            val meteringPoint = previewView.meteringPointFactory.createPoint(point.x, point.y)
                            val action = androidx.camera.core.FocusMeteringAction.Builder(meteringPoint).build()
                            camera?.cameraControl?.startFocusAndMetering(action)
                        }
                    }
            )
            Box(
                Modifier.fillMaxSize().padding(22.dp)
                    .border(
                        BorderStroke(2.dp, if (sharpFrame && !lowLight) Color(0xFF43C75A) else Color.White.copy(alpha = 0.6f)),
                        MaterialTheme.shapes.large
                    )
            )
            Column(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            lowLight -> "النور ضعيف"
                            !sharpFrame -> "ثبّت إيدك"
                            else -> "قرّب شوية"
                        },
                        color = Color.White,
                        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = AgroReadexPro)
                    )
                    IconButton(enabled = !captureBusy, onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق الكاميرا", tint = Color.White)
                    }
                }
                Text(
                    if (outputMegapixels > 0f) "أعلى دقة JPEG متاحة: ${"%.1f".format(outputMegapixels)} MP"
                    else "جارٍ اختيار أعلى دقة متاحة",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = AgroReadexPro)
                )
                if (cameraError.isNotBlank()) Text(cameraError, color = Color(0xFFFFB4AB))
            }
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp),
                shape = CircleShape,
                color = if (captureBusy) Color.Gray else MaterialTheme.colorScheme.primary
            ) {
                Button(
                    enabled = !captureBusy && imageCapture != null,
                    onClick = {
                        val capture = imageCapture ?: return@Button
                        captureBusy = true
                        outputFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
                        outputFile.delete()
                        if (!sharpFrame) {
                            captureBusy = false
                            cameraError = "الصورة غير ثابتة أو غير واضحة؛ ثبّت إيدك وقرّب شوية ثم حاول تاني."
                            return@Button
                        }
                        val options = ImageCapture.OutputFileOptions.Builder(outputFile).build()
                        capture.takePicture(
                            options,
                            mainExecutor,
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                                    captureBusy = false
                                    onCaptured(outputFile)
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    captureBusy = false
                                    cameraError = "فشل حفظ الصورة: ${exception.message ?: exception.javaClass.simpleName}"
                                }
                            }
                        )
                    },
                    modifier = Modifier.size(76.dp),
                    shape = CircleShape
                ) {
                    Text(if (captureBusy) "…" else "●", style = MaterialTheme.typography.headlineMedium)
                }
            }
        }
    }
}

private fun chooseCaptureSelector(
    provider: ProcessCameraProvider,
    extensions: ExtensionsManager?,
    baseSelector: CameraSelector,
    lowLight: Boolean
): CameraSelector {
    val manager = extensions ?: return baseSelector
    val basePixels = highestJpegSize(provider, baseSelector)?.let { it.width.toLong() * it.height } ?: 0L
    val mode = if (lowLight) ExtensionMode.NIGHT else ExtensionMode.HDR
    return try {
        if (!manager.isExtensionAvailable(baseSelector, mode)) return baseSelector
        val extensionSelector = manager.getExtensionEnabledCameraSelector(baseSelector, mode)
        val extensionPixels = highestJpegSize(provider, extensionSelector)?.let { it.width.toLong() * it.height } ?: 0L
        if (basePixels > 0L && extensionPixels >= basePixels) extensionSelector else baseSelector
    } catch (_: Exception) {
        baseSelector
    }
}

private fun highestJpegSize(provider: ProcessCameraProvider, selector: CameraSelector): Size? = try {
    val info = provider.getCameraInfo(selector)
    val map = Camera2CameraInfo.from(info)
        .getCameraCharacteristic(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
    map?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width.toLong() * it.height }
} catch (_: Exception) {
    null
}

private data class FrameQuality(
    val luma: Float,
    val sharp: Boolean,
    val steady: Boolean,
    val sample: IntArray
)

private fun inspectFrame(
    image: androidx.camera.core.ImageProxy,
    previousSample: IntArray?
): FrameQuality {
    val plane = image.planes.firstOrNull() ?: return FrameQuality(128f, false, false, intArrayOf())
    val buffer = plane.buffer.duplicate()
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    val stepX = (image.width / 48).coerceAtLeast(1)
    val stepY = (image.height / 48).coerceAtLeast(1)
    var sum = 0L
    var differences = 0L
    var count = 0
    var edges = 0
    val samples = ArrayList<Int>(2304)
    var y = 0
    while (y < image.height) {
        var previous: Int? = null
        var x = 0
        while (x < image.width) {
            val index = y * rowStride + x * pixelStride
            if (index < buffer.limit()) {
                val value = buffer.get(index).toInt() and 0xff
                samples.add(value)
                sum += value
                count++
                previous?.let {
                    differences += kotlin.math.abs(value - it)
                    edges++
                }
                previous = value
            }
            x += stepX
        }
        y += stepY
    }
    val luma = if (count == 0) 128f else sum.toFloat() / count
    val sharpness = if (edges == 0) 0f else differences.toFloat() / edges
    val sample = samples.toIntArray()
    val motion = if (previousSample == null || previousSample.size != sample.size) {
        Float.POSITIVE_INFINITY
    } else {
        sample.indices.sumOf { kotlin.math.abs(sample[it] - previousSample[it]).toLong() }
            .toFloat() / sample.size.coerceAtLeast(1)
    }
    return FrameQuality(luma, sharpness > 8f, motion < 18f, sample)
}
