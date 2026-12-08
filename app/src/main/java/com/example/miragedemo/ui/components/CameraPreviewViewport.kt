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
 * Live CameraX viewport bound to Compose lifecycle, with seamless transition to a frozen
 * camera frame or user-picked static image when paused/inspecting.
 */
@Composable
fun CameraPreviewViewport(
    lensFacing: Int,
    isLivePaused: Boolean,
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

    val currentPaused = rememberUpdatedState(isLivePaused)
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
            maxLongSideProvider = { currentMaxSide.value },
            onUprightFrameReady = { bitmap, done ->
                currentFrameCallback.value(bitmap, done)
            }
        )
    }

    LaunchedEffect(lensFacing, lifecycleOwner, previewView) {
        try {
            val cameraProvider = ProcessCameraProvider.getInstance(context).await()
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
            currentErrorCallback.value(
                exc.localizedMessage ?: "No available camera found on this device/emulator."
            )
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
