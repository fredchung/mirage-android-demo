package com.example.miragedemo.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Provisions the 21.6 MB 2-bit quantized `mirage.cact` weights file.
 *
 * Resolution order:
 * 1. Already cached & size-verified in `context.filesDir/models/mirage.cact` -> instant reuse.
 * 2. Bundled in APK `assets/mirage.cact` -> streamed once to internal storage for native C++ `ifstream`.
 * 3. Fallback HTTPS download from Hugging Face (`Cactus-Compute/mirage`) with SHA-256 verification.
 */
class MirageModelRepository(private val appContext: Context) {

    companion object {
        const val ASSET_FILE_NAME = "mirage.cact"
        private const val EXPECTED_MIN_BYTES = 20_000_000L
        private const val EXPECTED_SHA256 =
            "4249a0f7515272ff76b9414bec17d7e7daf84b15b66c7fb4f17fce1e66f9f237"
        private const val HF_FALLBACK_URL =
            "https://huggingface.co/Cactus-Compute/mirage/resolve/76c1e9e53381aca8fc3843c636216c96ff220122/mirage.cact"
    }

    suspend fun ensureModelWeights(
        onProgress: (message: String, fraction: Float?) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val modelsDir = File(appContext.filesDir, "models").apply { mkdirs() }
            val targetFile = File(modelsDir, ASSET_FILE_NAME)

            // 1. Fast path: already provisioned in internal filesDir
            if (targetFile.exists() && targetFile.length() >= EXPECTED_MIN_BYTES) {
                return@runCatching targetFile
            }

            // 2. Check bundled APK assets/mirage.cact (offline out-of-the-box)
            val bundledAssets = appContext.assets.list("")?.toSet().orEmpty()
            if (ASSET_FILE_NAME in bundledAssets) {
                onProgress("Unpacking bundled 21.6 MB mirage.cact...", null)
                val tempFile = File(modelsDir, "$ASSET_FILE_NAME.tmp")
                appContext.assets.open(ASSET_FILE_NAME).use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var copied = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            onProgress(
                                "Preparing bundled mirage.cact (${formatMb(copied)} MB)...",
                                (copied.toFloat() / 21_620_000f).coerceIn(0f, 1f)
                            )
                        }
                    }
                }
                if (targetFile.exists()) targetFile.delete()
                check(tempFile.renameTo(targetFile)) { "Failed moving unpacked mirage.cact into place" }
                return@runCatching targetFile
            }

            // 3. Fallback: download from Hugging Face Cactus-Compute/mirage & verify SHA-256
            onProgress("Downloading mirage.cact (21.6 MB) from Hugging Face...", 0f)
            val tempDownload = File(modelsDir, "$ASSET_FILE_NAME.download")
            val digest = MessageDigest.getInstance("SHA-256")
            val connection = (URL(HF_FALLBACK_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
            }

            try {
                connection.connect()
                val responseCode = connection.responseCode
                check(responseCode in 200..299) {
                    "Hugging Face download failed with HTTP $responseCode"
                }
                val contentLength = connection.contentLengthLong.takeIf { it > 0 } ?: 21_620_000L

                connection.inputStream.use { input ->
                    FileOutputStream(tempDownload).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            val fraction = (downloaded.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                            onProgress(
                                "Downloading mirage.cact (${formatMb(downloaded)} / ${formatMb(contentLength)} MB)",
                                fraction
                            )
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }

            onProgress("Verifying SHA-256 checksum...", 1f)
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actualSha.equals(EXPECTED_SHA256, ignoreCase = true)) {
                tempDownload.delete()
                error("SHA-256 mismatch for mirage.cact (expected $EXPECTED_SHA256, got $actualSha)")
            }

            if (targetFile.exists()) targetFile.delete()
            check(tempDownload.renameTo(targetFile)) { "Failed renaming verified mirage.cact" }
            targetFile
        }
    }

    private fun formatMb(bytes: Long): String =
        String.format(java.util.Locale.US, "%.1f", bytes / (1024f * 1024f))
}
