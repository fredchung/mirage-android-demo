package com.example.miragedemo.camera

import androidx.concurrent.futures.CallbackToFutureAdapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

@OptIn(ExperimentalCoroutinesApi::class)
class CameraProviderAwaitTest {

    @Test
    fun awaitWithoutCancellingDoesNotCancelUnderlyingFutureWhenCoroutineIsCancelled() = runTest {
        lateinit var capturedCompleter: CallbackToFutureAdapter.Completer<String>
        val future = CallbackToFutureAdapter.getFuture { completer ->
            capturedCompleter = completer
            "test-provider-init"
        }

        val directExecutor = Executor { it.run() }
        val waiterJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            future.awaitWithoutCancelling(directExecutor)
        }

        waiterJob.cancel()
        assertFalse("Underlying future must NOT be cancelled when coroutine cancels", future.isCancelled)
        assertFalse("Underlying future should still be pending", future.isDone)

        val resolvedDeferred = async(UnconfinedTestDispatcher(testScheduler)) {
            future.awaitWithoutCancelling(directExecutor)
        }

        capturedCompleter.set("provider-ready")
        assertTrue(future.isDone)
        assertFalse(future.isCancelled)
        assertEquals("provider-ready", resolvedDeferred.await())
    }

    @Test
    fun awaitWithoutCancellingUnwrapsExecutionExceptionCause() = runTest {
        val rootCause = IllegalStateException("Camera HAL unavailable")
        val future = CallbackToFutureAdapter.getFuture<String> { completer ->
            completer.setException(rootCause)
            "failing-init"
        }

        val directExecutor = Executor { it.run() }
        var thrown: Throwable? = null
        try {
            future.awaitWithoutCancelling(directExecutor)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            thrown = t
        }

        assertSame(rootCause, thrown)
    }
}
