package com.karen.ai

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Shared, integrity-checked MediaPipe model downloader for preview and phone-wide gestures.
 */
object HandModelRepository {
    private const val MODEL_FILE_NAME = "hand_landmarker.task"
    private const val EXPECTED_BYTES = 7_819_105L
    private const val EXPECTED_SHA256 = "fbc2a30080c3c557093b5ddfc334698132eb341044ccee322ccf8bcf3607cde1"
    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 90_000
    private const val MAX_ATTEMPTS_PER_SOURCE = 2

    private val modelSources = listOf(
        HandGestureAnalyzer.MODEL_URL,
        "https://github.com/sanderdesnaijer/mediapipe-model-mirrors/releases/download/v1/hand_landmarker.task",
        "https://huggingface.co/ipsilondev/mediapipe-hand-landmarker/resolve/main/hand_landmarker.task?download=true"
    )

    @Synchronized
    fun ensureModel(context: Context): File {
        val destination = File(context.filesDir, MODEL_FILE_NAME)
        if (isValidModel(destination)) return destination

        destination.delete()
        val temporary = File(context.filesDir, "$MODEL_FILE_NAME.download")
        temporary.delete()
        val failures = mutableListOf<String>()

        for (source in modelSources) {
            var sourceSucceeded = false
            for (attempt in 1..MAX_ATTEMPTS_PER_SOURCE) {
                temporary.delete()
                try {
                    download(source, temporary)
                    if (!isValidModel(temporary)) {
                        throw IOException("Downloaded model failed size/SHA-256 validation")
                    }
                    if (!temporary.renameTo(destination)) {
                        throw IOException("Could not save the verified model")
                    }
                    sourceSucceeded = true
                    break
                } catch (error: Exception) {
                    temporary.delete()
                    val host = runCatching { URL(source).host }.getOrDefault("model server")
                    failures += "$host attempt $attempt: ${error.message ?: error.javaClass.simpleName}"
                    if (error.message?.contains("HTTP 416") == true) break
                }
            }
            if (sourceSucceeded) return destination
        }

        throw IOException(
            "Hand model download failed from all sources. " +
                failures.joinToString(" | ").take(900)
        )
    }

    private fun download(source: String, target: File) {
        val connection = (URL(source).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            useCaches = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("User-Agent", "KAREN-AI-Android")
            // No Range header: always request a fresh, complete model file.
        }
        try {
            val responseCode = connection.responseCode
            if (responseCode != HttpURLConnection.HTTP_OK) {
                val detail = runCatching {
                    (connection.errorStream ?: connection.inputStream)
                        .bufferedReader()
                        .use { it.readText().take(180) }
                }.getOrNull().orEmpty()
                throw IOException("HTTP $responseCode${if (detail.isBlank()) "" else ": $detail"}")
            }

            val advertisedLength = connection.contentLengthLong
            if (advertisedLength > 0L && advertisedLength != EXPECTED_BYTES) {
                throw IOException("Unexpected Content-Length $advertisedLength (expected $EXPECTED_BYTES)")
            }

            var total = 0L
            connection.inputStream.buffered().use { input ->
                target.outputStream().buffered().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > EXPECTED_BYTES) throw IOException("Model response is larger than expected")
                        output.write(buffer, 0, count)
                    }
                }
            }
            if (total != EXPECTED_BYTES) {
                throw IOException("Incomplete model: received $total of $EXPECTED_BYTES bytes")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun isValidModel(file: File): Boolean {
        if (!file.isFile || file.length() != EXPECTED_BYTES) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        return actual.equals(EXPECTED_SHA256, ignoreCase = true)
    }
}
