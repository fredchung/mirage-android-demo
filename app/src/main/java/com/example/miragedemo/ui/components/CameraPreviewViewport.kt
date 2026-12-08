package com.example.miragedemo.ui.components

import android.graphics.Bitmap
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.concurrent.futures.await
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.miragedemo.camera.MirageFrameAnalyzer
import java.util.concurrent.Executors

/**
 * Live CameraX viewport bound to Compose lifecycle and screen/window visibility:
 * - Unbinds CameraX completely (`cameraProvider.unbindAll()`) whenever [isAppVisible] becomes false
 *   (app backgrounded or screen turned off) so zero camera sensor or inference power is consumed.
 * - Enforces [samplingIntervalMs] in [MirageFrameAnalyzer] before `Bitmap` conversion.
 */
@Composable
fun CameraPreviewViewport(
    lensFacing: Int,
    isAppVisible: Boolean,
    isLivePaused: Boolean,
    samplingIntervalMs: Long,
    analysisMaxLongSide: Int,
    staticOrFrozenBitmap: Bitmap?,
    onLiveFrameReady: (uprightBitmap: Bitmap, onComplete: () -> Unit) -> Unit,
    onCameraError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (staticOrFrozenBitmap != null) {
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
    val lifecycleOwner = LocalLifecycleOwner.current

    val effectivePaused = isLivePaused || !isAppVisible
    val currentPaused = rememberUpdatedState(effectivePaused)
    val currentSamplingMs = rememberUpdatedState(samplingIntervalMs)
    val currentMaxSide = rememberUpdatedState(analysisMaxLongSide)
    val currentFrameCallback = rememberUpdatedState(onLiveFrameReady)
    val currentErrorCallback = rememberUpdatedState(onCameraError)

    val previewView = remember(context) {
        PreviewView(context).apply {
            // COMPATIBLE (TextureView) composes cleanly beneath Compose Canvas & translucent M3 sheets
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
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
            onUprightFrameReady = { bitmap, done ->
                currentFrameCallback.value(bitmap, done)
            }
        )
    }

    // Reset throttle window whenever user changes sampling interval or returns to foreground
    LaunchedEffect(samplingIntervalMs, isAppVisible, isLivePaused) {
        if (isAppVisible && !isLivePaused) {
            frameAnalyzer.resetThrottle()
        }
    }

    LaunchedEffect(isAppVisible, lensFacing, lifecycleOwner, previewView) {
        try {
            val cameraProvider = ProcessCameraProvider.getInstance(context).await()
            if (!isAppVisible) {
                // App is backgrounded or screen is off: power down CameraX sensor & ISP immediately
                cameraProvider.unbindAll()
                return@LaunchedEffect
            }

            val preview = Preview.Builder()
                .build()
                .also { it.surfaceProvider = previewView.surfaceProvider }

            val imageAnalysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
                .also { it.setAnalyzer(analysisExecutor, frameAnalyzer) }

            val requestedSelector = CameraSelector.Builder()
                .requireLensFacing(lensFacing)
                .build()

            val effectiveSelector = if (runCatching {
                    cameraProvider.hasCamera(requestedSelector)
                }.getOrDefault(false)
            ) {
                requestedSelector
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }

            cameraProvider.unbindAll()
            cameraProvider.bindToLifecycle(
                lifecycleOwner,
                effectiveSelector,
                preview,
                imageAnalysis
            )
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
                ProcessCameraProvider.getInstance(context).takeIf { it.isDone }?.get()?.unbindAll()
            }
            analysisExecutor.shutdown()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    )
}
