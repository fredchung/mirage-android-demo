package com.example.miragedemo.camera

import android.content.Context
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Awaits a [ListenableFuture] without cancelling the underlying future if the calling coroutine
 * is cancelled.
 *
 * In CameraX 1.4.x, `ProcessCameraProvider.getInstance(context)` returns a chain wrapping a
 * process-wide singleton `mCameraXInitializeFuture`. Calling `androidx.concurrent.futures.await()`
 * registers `future.cancel(false)` on coroutine cancellation, which permanently poisons that
 * singleton future and causes subsequent binds to throw `CancellationException("Task was cancelled.")`.
 */
suspend fun <T> ListenableFuture<T>.awaitWithoutCancelling(executor: Executor): T {
    if (isDone) {
        return try {
            get()
        } catch (e: ExecutionException) {
            throw (e.cause ?: e)
        }
    }

    return suspendCancellableCoroutine { continuation ->
        addListener(
            {
                if (!continuation.isActive) return@addListener
                try {
                    continuation.resume(get())
                } catch (e: ExecutionException) {
                    continuation.resumeWithException(e.cause ?: e)
                } catch (t: Throwable) {
                    continuation.resumeWithException(t)
                }
            },
            executor
        )
    }
}

/**
 * Resolves [ProcessCameraProvider] for [context]'s application context without risking
 * cancellation of CameraX's singleton initialization future when a Compose effect leaves
 * or restarts during layout/rotation transitions.
 */
suspend fun awaitCameraProviderSafely(context: Context): ProcessCameraProvider {
    val appContext = context.applicationContext ?: context
    return ProcessCameraProvider.getInstance(appContext)
        .awaitWithoutCancelling(ContextCompat.getMainExecutor(appContext))
}
