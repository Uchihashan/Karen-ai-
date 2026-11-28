package com.karen.ai

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile

/**
 * Downloads the MediaPipe hand-landmarker task file with bounded retries
 * and HTTP Range resume support. A completed file is validated before use.
 */
object HandModelDownloader {
    private const val MIN_MODEL_BYTES = 1_000_000L
    private const val MAX_ATTEMPTS = 4
    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val BUFFER_SIZE = 64 * 1024

    @Throws(IOException::class, InterruptedException::class)
    fun ensureDownloaded(url: String, destination: File, onProgress: (String) -> Unit = {}) {
        if (isValidModel(destination)) {
            onProgress("Hand-tracking model ready.")
            return
        }

        destination.parentFile?.mkdirs()
        val partial = File(destination.parentFile, destination.name + ".part")
        if (destination.exists()) destination.delete()

        var lastError: Exception? = null
        for (attempt in 1..MAX_ATTEMPTS) {
            try {
                val existingBytes = if (partial.exists()) partial.length() else 0L
                onProgress(
                    if (existingBytes > 0L) {
                        "Resuming hand model download (attempt $attempt/$MAX_ATTEMPTS)..."
                    } else {
                        "Downloading hand model (attempt $attempt/$MAX_ATTEMPTS)..."
                    }
                )

                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "KAREN-AI-Android")
                    setRequestProperty("Accept-Encoding", "identity")
                    if (existingBytes > 0L) setRequestProperty("Range", "bytes=$existingBytes-")
                }

                try {
                    val response = connection.responseCode
                    if (response == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L) {
                        // Append only when the server confirms the requested byte range.
                    } else if (response == HttpURLConnection.HTTP_OK) {
                        // Server ignored Range: restart cleanly instead of corrupting the file.
                        if (existingBytes > 0L) partial.delete()
                    } else {
                        throw IOException("Model server returned HTTP $response")
                    }

                    val append = response == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L
                    val expectedTotal = if (response == HttpURLConnection.HTTP_PARTIAL) {
                        connection.getHeaderField("Content-Range")
                            ?.substringAfterLast("/")
                            ?.toLongOrNull()
                    } else {
                        connection.getHeaderFieldLong("Content-Length", -1L).takeIf { it >= 0L }
                    }

                    connection.inputStream.use { input ->
                        RandomAccessFile(partial, "rw").use { output ->
                            if (!append) output.setLength(0L)
                            else output.seek(output.length())
                            val buffer = ByteArray(BUFFER_SIZE)
                            var lastReported = -1L
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                val current = output.length()
                                if (current / (512 * 1024) != lastReported / (512 * 1024)) {
                                    lastReported = current
                                    val total = expectedTotal?.let { " / $it bytes" } ?: " bytes"
                                    onProgress("Downloading hand model: $current$total")
                                }
                            }
                            output.fd.sync()
                        }
                    }
                } finally {
                    connection.disconnect()
                }

                if (!isValidModel(partial)) {
                    throw IOException("Downloaded hand model is incomplete or invalid.")
                }
                if (destination.exists() && !destination.delete()) {
                    throw IOException("Could not replace the old hand model file.")
                }
                if (!partial.renameTo(destination)) {
                    partial.copyTo(destination, overwrite = true)
                    partial.delete()
                }
                if (!isValidModel(destination)) {
                    destination.delete()
                    throw IOException("Hand model validation failed after saving.")
                }
                onProgress("Hand-tracking model downloaded and verified.")
                return
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                onProgress("Hand model download interrupted (attempt $attempt/$MAX_ATTEMPTS).")
                if (attempt < MAX_ATTEMPTS) {
                    Thread.sleep(800L * attempt)
                }
            }
        }

        throw IOException(
            "Could not download the hand-tracking model after $MAX_ATTEMPTS attempts. Check internet and try again. " +
                (lastError?.message ?: ""),
            lastError
        )
    }

    fun isValidModel(file: File): Boolean {
        if (!file.isFile || file.length() < MIN_MODEL_BYTES) return false
        return try {
            // MediaPipe .task assets are ZIP containers. Opening the archive catches
            // truncated downloads and HTML error pages masquerading as model files.
            ZipFile(file).use { zip -> zip.entries().hasMoreElements() }
        } catch (_: Exception) {
            false
        }
    }
}
