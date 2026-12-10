package com.example.miragedemo.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.Log
import android.util.Rational
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.miragedemo.camera.MirageFrameAnalyzer
import com.example.miragedemo.camera.awaitCameraProviderSafely
import com.example.miragedemo.model.FrameCoordinateMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Live CameraX viewport bound to Compose lifecycle, display rotation, and screen visibility:
 * - Groups [Preview] and [ImageAnalysis] via [UseCaseGroup] + [PreviewView.getViewPort] so both
 *   streams crop to the exact same WYSIWYG sensor region across portrait, landscape, 180° flips,
 *   and split-screen/tablet aspect ratios.
 * - Uses [DisplayManager.DisplayListener], `OnLayoutChangeListener`, `onSizeChanged`, and
 *   `LocalConfiguration` to keep `targetRotation` and `ViewPort` synchronized without recreating
 *   the Activity.
 * - Publishes `previewView.sensorToViewTransform` on layout and stream changes so overlays align
 *   1:1 with the displayed preview pixels.
 * - Unbinds CameraX completely (`cameraProvider.unbindAll()`) whenever [isAppVisible] becomes false.
 */
@Composable
fun CameraPreviewViewport(
    lensFacing: Int,
    isAppVisible: Boolean,
    isLivePaused: Boolean,
    samplingIntervalMs: Long,
    analysisMaxLongSide: Int,
    captureGenerationProvider: () -> Long,
    staticOrFrozenBitmap: Bitmap?,
    onLiveFrameReady: (
        uprightBitmap: Bitmap,
        metadata: FrameCoordinateMetadata,
        captureGeneration: Long,
        onComplete: () -> Unit
    ) -> Unit,
    onRotationChanged: () -> Unit,
    onSensorToViewTransformChanged: (FloatArray?) -> Unit,
    onCameraError: (String) -> Unit,
    modifier: Modifier = Modifier,
    expectedViewportSizePx: IntSize = IntSize.Zero,
    onCameraBound: () -> Unit = {}
) {
    if (staticOrFrozenBitmap != null) {
        LaunchedEffect(Unit) {
            onSensorToViewTransformChanged(null)
        }
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color(0xFF070B10)),
            contentAlignment = Alignment.Center
        ) {
            Image(
                bitmap = staticOrFrozenBitmap.asImageBitmap(),
                contentDescription = "Analyzed image frame",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
        return
    }

    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    val lifecycleOwner = LocalLifecycleOwner.current
    val configuration = LocalConfiguration.current

    val effectivePaused = isLivePaused || !isAppVisible
    val currentPaused = rememberUpdatedState(effectivePaused)
    val currentSamplingMs = rememberUpdatedState(samplingIntervalMs)
    val currentMaxSide = rememberUpdatedState(analysisMaxLongSide)
    val currentLensFacing = rememberUpdatedState(lensFacing)
    val currentGenProvider = rememberUpdatedState(captureGenerationProvider)
    val currentFrameCallback = rememberUpdatedState(onLiveFrameReady)
    val currentRotationChanged = rememberUpdatedState(onRotationChanged)
    val currentTransformCallback = rememberUpdatedState(onSensorToViewTransformChanged)
    val currentErrorCallback = rememberUpdatedState(onCameraError)
    val currentCameraBound = rememberUpdatedState(onCameraBound)

    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    val previewView = remember(context) {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            // COMPATIBLE (TextureView) composes cleanly beneath Compose Canvas & translucent M3 sheets
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    var displayRotation by remember {
        mutableIntStateOf(resolveDisplayRotation(previewView, context))
    }
    val currentDisplayRotation = rememberUpdatedState(displayRotation)
    var viewportSize by remember { mutableStateOf(expectedViewportSizePx) }

    var boundPreview by remember { mutableStateOf<Preview?>(null) }
    var boundImageAnalysis by remember { mutableStateOf<ImageAnalysis?>(null) }
    var lastPublishedTransform by remember { mutableStateOf<FloatArray?>(null) }

    fun refreshSensorToViewTransform() {
        runCatching {
            if (!previewView.isAttachedToWindow || previewView.width <= 0 || previewView.height <= 0) {
                return@runCatching
            }
            val matrix = previewView.sensorToViewTransform
            val values = if (matrix != null) {
                FloatArray(9).also { matrix.getValues(it) }
            } else {
                null
            }
            val unchanged = when {
                values == null && lastPublishedTransform == null -> true
                values != null && lastPublishedTransform != null ->
                    values.contentEquals(lastPublishedTransform)
                else -> false
            }
            if (!unchanged) {
                lastPublishedTransform = values?.copyOf()
                currentTransformCallback.value(values)
            }
        }
    }

    val analysisExecutor = remember {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "MirageCameraAnalyzer").apply { isDaemon = true }
        }
    }

    val frameAnalyzer = remember(analysisExecutor) {
        MirageFrameAnalyzer(
            isPausedProvider = { currentPaused.value },
            samplingIntervalMsProvider = { currentSamplingMs.value },
            maxLongSideProvider = { currentMaxSide.value },
            displayRotationProvider = { currentDisplayRotation.value },
            isFrontCameraProvider = {
                currentLensFacing.value == CameraSelector.LENS_FACING_FRONT
            },
            captureGenerationProvider = { currentGenProvider.value() },
            onUprightFrameReady = { bitmap, metadata, generation, done ->
                currentFrameCallback.value(bitmap, metadata, generation, done)
            }
        )
    }

    // Safety net: synchronize display rotation when Compose Configuration changes
    LaunchedEffect(configuration) {
        val resolved = resolveDisplayRotation(previewView, context)
        if (resolved != displayRotation) {
            displayRotation = resolved
            boundPreview?.targetRotation = resolved
            boundImageAnalysis?.targetRotation = resolved
            currentRotationChanged.value()
        }
        previewView.post { refreshSensorToViewTransform() }
    }

    DisposableEffect(previewView, context, lifecycleOwner) {
        if (previewView.width > 0 && previewView.height > 0) {
            val currentSize = IntSize(previewView.width, previewView.height)
            if (currentSize != viewportSize) {
                viewportSize = currentSize
            }
        }

        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val displayListener = object : DisplayManager.DisplayListener {
            override fun onDisplayChanged(displayId: Int) {
                val activeDisplayId = previewView.display?.displayId
                if (activeDisplayId != null && activeDisplayId != displayId) return

                val newRot = resolveDisplayRotation(previewView, context)
                if (newRot != displayRotation) {
                    displayRotation = newRot
                    boundPreview?.targetRotation = newRot
                    boundImageAnalysis?.targetRotation = newRot
                    currentRotationChanged.value()
                }
                previewView.post { refreshSensorToViewTransform() }
            }

            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
        }
        displayManager?.registerDisplayListener(displayListener, null)

        val layoutListener = View.OnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val w = right - left
            val h = bottom - top
            if (w > 0 && h > 0) {
                if (viewportSize.width != w || viewportSize.height != h) {
                    viewportSize = IntSize(w, h)
                }
                val newRot = resolveDisplayRotation(previewView, context)
                if (newRot != displayRotation) {
                    displayRotation = newRot
                    boundPreview?.targetRotation = newRot
                    boundImageAnalysis?.targetRotation = newRot
                    currentRotationChanged.value()
                }
                previewView.post { refreshSensorToViewTransform() }
            }
        }
        previewView.addOnLayoutChangeListener(layoutListener)

        val streamObserver = Observer<PreviewView.StreamState> { state ->
            if (state == PreviewView.StreamState.STREAMING) {
                previewView.post { refreshSensorToViewTransform() }
            }
        }
        previewView.previewStreamState.observe(lifecycleOwner, streamObserver)

        onDispose {
            displayManager?.unregisterDisplayListener(displayListener)
            previewView.removeOnLayoutChangeListener(layoutListener)
            previewView.previewStreamState.removeObserver(streamObserver)
        }
    }

    // Reset throttle window whenever user changes sampling interval or returns to foreground
    LaunchedEffect(samplingIntervalMs, isAppVisible, isLivePaused) {
        if (isAppVisible && !isLivePaused) {
            frameAnalyzer.resetThrottle()
        }
    }

    val viewportAspectBucket = if (viewportSize.width > 0 && viewportSize.height > 0) {
        ((viewportSize.width.toFloat() / viewportSize.height.toFloat()) * 20f).roundToInt()
    } else {
        0
    }

    // Resolve ProcessCameraProvider once per composition lifetime without ever cancelling
    // CameraX's singleton initialization ListenableFuture on layout/rotation restarts.
    LaunchedEffect(appContext) {
        if (cameraProvider == null) {
            try {
                cameraProvider = awaitCameraProviderSafely(appContext)
            } catch (ce: CancellationException) {
                throw ce
            } catch (exc: Exception) {
                Log.e("CameraPreviewViewport", "Failed initializing ProcessCameraProvider", exc)
                if (isAppVisible) {
                    currentErrorCallback.value(
                        exc.localizedMessage ?: "Failed initializing CameraX provider."
                    )
                }
            }
        }
    }

    LaunchedEffect(
        cameraProvider,
        isAppVisible,
        lensFacing,
        displayRotation,
        viewportAspectBucket,
        lifecycleOwner,
        previewView
    ) {
        val provider = cameraProvider ?: return@LaunchedEffect
        try {
            if (!isAppVisible) {
                // App is backgrounded or screen is off: power down CameraX sensor & ISP immediately
                provider.unbindAll()
                boundPreview = null
                boundImageAnalysis = null
                lastPublishedTransform = null
                currentTransformCallback.value(null)
                return@LaunchedEffect
            }

            // Coalesce simultaneous displayRotation + viewportAspectBucket updates during a rotation
            if (boundPreview != null) {
                delay(40L)
            }

            // Always unbind before setting surfaceProvider & rebinding to avoid stale TextureView surfaces
            provider.unbindAll()

            val preview = Preview.Builder()
                .setTargetRotation(displayRotation)
                .build()
                .also { it.surfaceProvider = previewView.surfaceProvider }

            val imageAnalysis = ImageAnalysis.Builder()
                .setTargetRotation(displayRotation)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
                .also {
                    if (!analysisExecutor.isShutdown) {
                        it.setAnalyzer(analysisExecutor, frameAnalyzer)
                    }
                }

            val requestedSelector = CameraSelector.Builder()
                .requireLensFacing(lensFacing)
                .build()

            val effectiveSelector = if (runCatching {
                    provider.hasCamera(requestedSelector)
                }.getOrDefault(false)
            ) {
                requestedSelector
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }

            val viewPort = previewView.getViewPort(displayRotation)
                ?: viewportSize.takeIf { it.width > 0 && it.height > 0 }?.let {
                    ViewPort.Builder(
                        Rational(it.width, it.height),
                        displayRotation
                    ).setScaleType(ViewPort.FILL_CENTER).build()
                }

            var boundWithGroup = false
            if (viewPort != null) {
                val useCaseGroup = UseCaseGroup.Builder()
                    .addUseCase(preview)
                    .addUseCase(imageAnalysis)
                    .setViewPort(viewPort)
                    .build()
                boundWithGroup = runCatching {
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        effectiveSelector,
                        useCaseGroup
                    )
                    true
                }.getOrElse { exc ->
                    Log.w("CameraPreviewViewport", "UseCaseGroup bind failed; falling back to direct bind", exc)
                    provider.unbindAll()
                    false
                }
            }

            if (!boundWithGroup) {
                preview.surfaceProvider = previewView.surfaceProvider
                provider.bindToLifecycle(
                    lifecycleOwner,
                    effectiveSelector,
                    preview,
                    imageAnalysis
                )
            }

            boundPreview = preview
            boundImageAnalysis = imageAnalysis
            frameAnalyzer.resetThrottle()
            currentCameraBound.value()
            previewView.post { refreshSensorToViewTransform() }
            previewView.postDelayed({ refreshSensorToViewTransform() }, 150L)
        } catch (ce: CancellationException) {
            throw ce
        } catch (exc: Exception) {
            Log.e("CameraPreviewViewport", "Failed binding CameraX use cases", exc)
            if (isAppVisible) {
                currentErrorCallback.value(
                    exc.localizedMessage ?: "No available camera found on this device/emulator."
                )
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                val provider = cameraProvider ?: ProcessCameraProvider.getInstance(appContext)
                    .takeIf { it.isDone && !it.isCancelled }
                    ?.get()
                provider?.unbindAll()
            }
            analysisExecutor.shutdown()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                if (size.width > 0 && size.height > 0 && size != viewportSize) {
                    viewportSize = size
                }
            }
            .background(Color.Black)
    )
}

private fun resolveDisplayRotation(previewView: PreviewView, context: Context): Int {
    previewView.display?.rotation?.let { return it }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        runCatching { context.display?.rotation }.getOrNull()?.let { return it }
    }
    @Suppress("DEPRECATION")
    return (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
        ?.defaultDisplay?.rotation
        ?: Surface.ROTATION_0
}
