package com.karen.ai

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Downloads the official MediaPipe hand-landmarker task file.
 *
 * Uses clean full GET requests (never HTTP Range resume), falls back across
 * independent mirrors, and validates the exact model bytes before use.
 */
object HandModelDownloader {
    private const val EXPECTED_MODEL_BYTES = 7_819_105L
    private const val EXPECTED_SHA256 = "fbc2a30080c3c557093b5ddfc334698132eb341044ccee322ccf8bcf3607cde1"
    private const val MAX_ATTEMPTS_PER_SOURCE = 2
    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 90_000
    private const val BUFFER_SIZE = 32 * 1024

    private val mirrorUrls = listOf(
        "https://github.com/sanderdesnaijer/mediapipe-model-mirrors/releases/download/v1/hand_landmarker.task",
        "https://huggingface.co/ipsilondev/mediapipe-hand-landmarker/resolve/main/hand_landmarker.task?download=true"
    )

    @Throws(IOException::class, InterruptedException::class)
    fun ensureDownloaded(url: String, destination: File, onProgress: (String) -> Unit = {}) {
        if (isValidModel(destination)) {
            onProgress("Hand-tracking model ready and verified.")
            return
        }

        destination.parentFile?.let { parent ->
            if (!parent.exists() && !parent.mkdirs()) {
                throw IOException("Could not create the model storage directory.")
            }
        }
        val partial = File(destination.parentFile, destination.name + ".part")
        destination.delete()
        partial.delete()

        val sources = (listOf(url) + mirrorUrls).distinct()
        val failures = mutableListOf<String>()

        sources.forEachIndexed { sourceIndex, source ->
            for (attempt in 1..MAX_ATTEMPTS_PER_SOURCE) {
                partial.delete()
                val host = runCatching { URL(source).host }.getOrDefault("model server")
                onProgress("Trying hand model source ${sourceIndex + 1}/${sources.size} ($host)...")

                try {
                    downloadFullFile(source, partial, onProgress)
                    if (!isValidModel(partial)) {
                        throw IOException("Downloaded file failed exact size, SHA-256, or model archive validation.")
                    }

                    if (destination.exists() && !destination.delete()) {
                        throw IOException("Could not replace the previous hand model.")
                    }
                    if (!partial.renameTo(destination)) {
                        partial.copyTo(destination, overwrite = true)
                        partial.delete()
                    }
                    if (!isValidModel(destination)) {
                        destination.delete()
                        throw IOException("Saved hand model failed integrity validation.")
                    }

                    onProgress("Hand-tracking model downloaded and verified.")
                    return
                } catch (error: InterruptedException) {
                    partial.delete()
                    Thread.currentThread().interrupt()
                    throw error
                } catch (error: Exception) {
                    partial.delete()
                    val detail = error.message ?: error.javaClass.simpleName
                    failures += "$host attempt $attempt: $detail"
                    onProgress("Hand model source failed ($host): $detail")

                    // A 416 response is a server/range rejection. Never retry that
                    // endpoint with the same request; immediately try another mirror.
                    if (detail.contains("HTTP 416")) break
                    if (attempt < MAX_ATTEMPTS_PER_SOURCE) Thread.sleep(500L * attempt)
                }
            }
        }

        throw IOException(
            "Could not download a valid hand-tracking model from any source. " +
                failures.joinToString(" | ").take(900)
        )
    }

    private fun downloadFullFile(source: String, target: File, onProgress: (String) -> Unit) {
        val connection = (URL(source).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            useCaches = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", "KAREN-AI-Android")
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty("Accept-Encoding", "identity")
            // Intentionally no Range header. Every attempt starts from byte zero.
        }

        try {
            val response = connection.responseCode
            if (response != HttpURLConnection.HTTP_OK) {
                val body = runCatching {
                    (connection.errorStream ?: connection.inputStream)
                        .bufferedReader()
                        .use { it.readText().take(180) }
                }.getOrNull().orEmpty()
                throw IOException("HTTP $response${if (body.isBlank()) "" else ": $body"}")
            }

            val contentLength = connection.contentLengthLong
            if (contentLength > 0L && contentLength != EXPECTED_MODEL_BYTES) {
                throw IOException("Unexpected Content-Length $contentLength (expected $EXPECTED_MODEL_BYTES).")
            }

            var totalBytes = 0L
            connection.inputStream.buffered().use { input ->
                FileOutputStream(target).use { rawOutput ->
                    val output = rawOutput.buffered()
                    val buffer = ByteArray(BUFFER_SIZE)
                    var lastProgressBucket = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        totalBytes += count
                        if (totalBytes > EXPECTED_MODEL_BYTES) {
                            throw IOException("Server returned more data than the expected model size.")
                        }
                        output.write(buffer, 0, count)
                        val progressBucket = totalBytes / (512 * 1024)
                        if (progressBucket > lastProgressBucket) {
                            lastProgressBucket = progressBucket
                            onProgress("Downloading hand model: $totalBytes / $EXPECTED_MODEL_BYTES bytes")
                        }
                    }
                    output.flush()
                    rawOutput.fd.sync()
                }
            }

            if (totalBytes != EXPECTED_MODEL_BYTES) {
                throw IOException("Incomplete model: received $totalBytes of $EXPECTED_MODEL_BYTES bytes.")
            }
        } finally {
            connection.disconnect()
        }
    }

    fun isValidModel(file: File): Boolean {
        if (!file.isFile || file.length() != EXPECTED_MODEL_BYTES) return false
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            val actualHash = digest.digest().joinToString("") {
                "%02x".format(it.toInt() and 0xff)
            }
            if (!actualHash.equals(EXPECTED_SHA256, ignoreCase = true)) return false

            // The MediaPipe .task asset is a ZIP container; verify it opens too.
            ZipFile(file).use { archive -> archive.entries().hasMoreElements() }
        } catch (_: Exception) {
            false
        }
    }
}
