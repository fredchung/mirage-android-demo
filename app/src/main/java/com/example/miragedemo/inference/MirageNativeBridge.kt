package com.example.miragedemo.inference

import android.graphics.Bitmap
import android.util.Log

/**
 * Low-level JNI bridge to `libmirage_jni.so` (which links official Cactus 4.2.2 `libcactus.a`
 * on `arm64-v8a` and `armeabi-v7a`).
 *
 * Uses raw UTF-8 `ByteArray` transfers across JNI to avoid Android Modified-UTF-8 pitfalls.
 */
object MirageNativeBridge {

    private const val TAG = "MirageNativeBridge"

    val isLibraryLoaded: Boolean = try {
        System.loadLibrary("mirage_jni")
        true
    } catch (err: UnsatisfiedLinkError) {
        Log.w(TAG, "libmirage_jni.so could not be loaded: ${err.message}")
        false
    }

    fun isHardwareEngineSupported(): Boolean =
        isLibraryLoaded && runCatching { nativeIsAbiSupported() }.getOrDefault(false)

    fun setThreads(threads: Int) {
        if (!isHardwareEngineSupported()) return
        nativeSetThreads(threads.coerceAtLeast(0))
    }

    fun loadModelFromFile(filePath: String): Result<Unit> {
        if (!isHardwareEngineSupported()) {
            return Result.failure(UnsupportedOperationException("Native Cactus ABI not supported on this device"))
        }
        val rc = nativeLoadModelFromFile(filePath.encodeToByteArray())
        return if (rc == 0) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException(lastError().ifBlank { "cactus_load failed ($rc)" }))
        }
    }

    fun describeBitmap(
        bitmap: Bitmap,
        optionsJson: String,
        language: String?,
        keywords: String?
    ): Result<String> {
        if (!isHardwareEngineSupported()) {
            return Result.failure(UnsupportedOperationException("Native Cactus ABI not supported on this device"))
        }
        val argbBitmap = if (bitmap.config == Bitmap.Config.ARGB_8888) {
            bitmap
        } else {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }
        val outBytes = nativeDescribeBitmapBytes(
            bitmap = argbBitmap,
            optionsUtf8 = optionsJson.encodeToByteArray(),
            languageUtf8 = language?.takeIf { it.isNotBlank() }?.encodeToByteArray(),
            keywordsUtf8 = keywords?.takeIf { it.isNotBlank() }?.encodeToByteArray()
        )
        if (argbBitmap !== bitmap) {
            argbBitmap.recycle()
        }
        return if (outBytes != null) {
            Result.success(outBytes.decodeToString())
        } else {
            Result.failure(IllegalStateException(lastError().ifBlank { "cactus_describe failed" }))
        }
    }

    fun lastError(): String {
        if (!isLibraryLoaded) return "Native JNI library not loaded"
        return runCatching {
            nativeLastErrorBytes()?.decodeToString().orEmpty()
        }.getOrDefault("")
    }

    private external fun nativeIsAbiSupported(): Boolean
    private external fun nativeSetThreads(threads: Int)
    private external fun nativeLoadModelFromFile(pathUtf8: ByteArray): Int
    @Suppress("unused")
    private external fun nativeLoadedModelsMask(): Int
    private external fun nativeLastErrorBytes(): ByteArray?
    private external fun nativeDescribeBitmapBytes(
        bitmap: Bitmap,
        optionsUtf8: ByteArray,
        languageUtf8: ByteArray?,
        keywordsUtf8: ByteArray?
    ): ByteArray?
}
