package com.chira.launch.install

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class DownloadTask(
    val id: String,
    val url: String,
    val destination: File,
    val expectedHash: String = "",
    val hashAlgorithm: String = "SHA-1",
    val expectedSize: Long = 0L
)

data class DownloadProgress(
    val completedFiles: Int,
    val totalFiles: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val activeFile: String
)

object HashVerifier {
    fun digestHex(file: File, algorithm: String = "SHA-1"): String {
        val md = MessageDigest.getInstance(algorithm)
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun matches(file: File, expectedHex: String, algorithm: String = "SHA-1"): Boolean {
        if (!file.exists()) return false
        if (expectedHex.isBlank()) return true
        return digestHex(file, algorithm).equals(expectedHex.trim(), ignoreCase = true)
    }
}

class ParallelDownloader(
    private val http: OkHttpClient,
    private val concurrency: Int = 12,
    private val maxRetries: Int = 3
) {
    suspend fun downloadAll(
        tasks: List<DownloadTask>,
        onProgress: (DownloadProgress) -> Unit
    ) = coroutineScope {
        val gate = Semaphore(concurrency.coerceIn(1, 16))
        val doneFiles = AtomicInteger(0)
        val totalBytes = tasks.sumOf { it.expectedSize.coerceAtLeast(0L) }
        val downloadedBytes = AtomicLong(0L)

        tasks.map { task ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    downloadSingle(task) { delta ->
                        val soFar = downloadedBytes.addAndGet(delta)
                        onProgress(
                            DownloadProgress(
                                completedFiles = doneFiles.get(),
                                totalFiles = tasks.size,
                                downloadedBytes = soFar,
                                totalBytes = totalBytes,
                                activeFile = task.destination.name
                            )
                        )
                    }
                    val finished = doneFiles.incrementAndGet()
                    onProgress(
                        DownloadProgress(
                            completedFiles = finished,
                            totalFiles = tasks.size,
                            downloadedBytes = downloadedBytes.get(),
                            totalBytes = totalBytes,
                            activeFile = task.destination.name
                        )
                    )
                }
            }
        }.awaitAll()
    }

    private suspend fun downloadSingle(task: DownloadTask, onBytes: (Long) -> Unit) =
        withContext(Dispatchers.IO) {
            if (task.destination.exists() &&
                HashVerifier.matches(task.destination, task.expectedHash, task.hashAlgorithm)
            ) {
                onBytes(task.destination.length())
                return@withContext
            }

            task.destination.parentFile?.mkdirs()
            val partFile = File(task.destination.parentFile, "${task.destination.name}.part")

            var lastError: Exception? = null
            for (attempt in 1..maxRetries) {
                try {
                    val rawExisting = if (partFile.exists()) partFile.length() else 0L
                    val existingLength = if (task.expectedSize > 0L && rawExisting >= task.expectedSize) {
                        partFile.delete()
                        0L
                    } else {
                        rawExisting
                    }
                    val reqBuilder = Request.Builder().url(task.url)
                    if (existingLength > 0L) {
                        reqBuilder.header("Range", "bytes=$existingLength-")
                    }
                    http.newCall(reqBuilder.build()).execute().use { resp ->
                        if (resp.code == 416) {
                            partFile.delete()
                            throw IllegalStateException("Range reset (HTTP 416) for ${task.destination.name}")
                        }
                        if (resp.code == 429) {
                            val retrySec = resp.header("Retry-After")?.toLongOrNull() ?: (attempt * 2L)
                            delay(retrySec.coerceIn(1L, 30L) * 1000L)
                            throw IllegalStateException("Rate limited (HTTP 429) for ${task.url}")
                        }
                        if (!resp.isSuccessful && resp.code != 206) {
                            throw IllegalStateException("HTTP ${resp.code} downloading ${task.url}")
                        }
                        val append = resp.code == 206 && existingLength > 0L
                        val body = resp.body ?: throw IllegalStateException("Empty body for ${task.url}")
                        FileOutputStream(partFile, append).use { out ->
                            val buf = ByteArray(16 * 1024)
                            body.byteStream().use { input ->
                                while (true) {
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    out.write(buf, 0, n)
                                    onBytes(n.toLong())
                                }
                            }
                        }
                    }

                    if (!HashVerifier.matches(partFile, task.expectedHash, task.hashAlgorithm)) {
                        partFile.delete()
                        throw IllegalStateException("${task.hashAlgorithm} mismatch for ${task.destination.name}")
                    }
                    if (task.destination.exists()) task.destination.delete()
                    if (!partFile.renameTo(task.destination)) {
                        partFile.copyTo(task.destination, overwrite = true)
                        partFile.delete()
                    }
                    return@withContext
                } catch (ex: Exception) {
                    if (ex is CancellationException) throw ex
                    lastError = ex
                    if (attempt < maxRetries) {
                        delay(attempt * 1000L)
                    }
                }
            }
            throw lastError ?: IllegalStateException("Failed downloading ${task.destination.name}")
        }
}
