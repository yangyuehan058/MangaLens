package com.mangalens.app.modelhub

import android.content.Context
import android.os.StatFs
import android.util.Log
import com.mangalens.app.core.ModelSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

data class DownloadTaskState(
    val modelId: String,
    val status: Status,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val speedBytesPerSec: Long = 0,
    val activeSourceName: String = "",
    val message: String? = null
) {
    enum class Status { IDLE, DOWNLOADING, VERIFYING, PAUSED, COMPLETED, FAILED }

    val progress: Float
        get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

/**
 * Resumable HTTP Range downloader with multi-mirror fallback (ModelScope CN -> HuggingFace global)
 * and atomic `.part` -> final rename.
 */
class ModelDownloader(
    private val context: Context,
    private val registry: ModelRegistry
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = mutableMapOf<String, Job>()

    private val _tasks = MutableStateFlow<Map<String, DownloadTaskState>>(emptyMap())
    val tasks: StateFlow<Map<String, DownloadTaskState>> = _tasks.asStateFlow()

    fun startDownload(spec: ModelSpec) {
        if (jobs[spec.id]?.isActive == true) return
        val job = scope.launch {
            runDownload(spec)
        }
        jobs[spec.id] = job
    }

    fun pauseDownload(modelId: String) {
        jobs[modelId]?.cancel()
        jobs.remove(modelId)
        _tasks.update { map ->
            val cur = map[modelId] ?: return@update map
            map + (modelId to cur.copy(status = DownloadTaskState.Status.PAUSED, speedBytesPerSec = 0))
        }
    }

    private fun runDownload(spec: ModelSpec) {
        val dir = registry.modelDir(spec).apply { mkdirs() }
        val stat = StatFs(dir.absolutePath)
        val freeBytes = stat.availableBlocksLong * stat.blockSizeLong
        val required = spec.sizeBytes + 100L * 1024 * 1024
        if (freeBytes < required) {
            _tasks.update {
                it + (spec.id to DownloadTaskState(
                    modelId = spec.id,
                    status = DownloadTaskState.Status.FAILED,
                    totalBytes = spec.sizeBytes,
                    message = "可用存储不足（需要至少 ${required / (1024 * 1024)} MB）"
                ))
            }
            return
        }

        val totalExpected = spec.downloadFiles.sumOf { it.sizeBytes }.coerceAtLeast(spec.sizeBytes)
        var finishedBytesAcrossFiles = 0L

        try {
            for (df in spec.downloadFiles) {
                val finalFile = File(dir, df.fileName)
                if (finalFile.exists() && finalFile.length() > 256L) {
                    finishedBytesAcrossFiles += finalFile.length()
                    continue
                }

                val partFile = File(dir, "${df.fileName}.part")
                var fileDone = false
                var lastErr: Exception? = null

                for (src in df.sources) {
                    try {
                        _tasks.update {
                            it + (spec.id to DownloadTaskState(
                                modelId = spec.id,
                                status = DownloadTaskState.Status.DOWNLOADING,
                                downloadedBytes = finishedBytesAcrossFiles + (if (partFile.exists()) partFile.length() else 0L),
                                totalBytes = totalExpected,
                                activeSourceName = src.name
                            ))
                        }

                        downloadSingleFileWithResume(
                            url = src.url,
                            partFile = partFile,
                            expectedSize = df.sizeBytes,
                            onProgress = { curBytes, totalForFile, speed ->
                                val grandTotal = maxOf(totalExpected, finishedBytesAcrossFiles + totalForFile)
                                _tasks.update {
                                    it + (spec.id to DownloadTaskState(
                                        modelId = spec.id,
                                        status = DownloadTaskState.Status.DOWNLOADING,
                                        downloadedBytes = finishedBytesAcrossFiles + curBytes,
                                        totalBytes = grandTotal,
                                        speedBytesPerSec = speed,
                                        activeSourceName = src.name
                                    ))
                                }
                            }
                        )

                        // Verify optional SHA256
                        if (!df.sha256.isNullOrBlank()) {
                            _tasks.update {
                                it + (spec.id to DownloadTaskState(
                                    modelId = spec.id,
                                    status = DownloadTaskState.Status.VERIFYING,
                                    downloadedBytes = finishedBytesAcrossFiles + partFile.length(),
                                    totalBytes = totalExpected,
                                    activeSourceName = "校验完整性…"
                                ))
                            }
                            val actual = ModelRegistry.sha256(partFile)
                            if (!actual.equals(df.sha256, ignoreCase = true)) {
                                partFile.delete()
                                error("SHA256 校验失败，已清理损坏分片")
                            }
                        }

                        if (!partFile.renameTo(finalFile)) {
                            partFile.copyTo(finalFile, overwrite = true)
                            partFile.delete()
                        }
                        finishedBytesAcrossFiles += finalFile.length()
                        fileDone = true
                        break
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        Log.w(TAG, "Source ${src.name} failed for ${df.fileName}: ${e.message}")
                        lastErr = e
                    }
                }

                if (!fileDone) {
                    throw lastErr ?: IllegalStateException("所有下载源均失败")
                }
            }

            registry.refreshInstalled()
            _tasks.update {
                it + (spec.id to DownloadTaskState(
                    modelId = spec.id,
                    status = DownloadTaskState.Status.COMPLETED,
                    downloadedBytes = totalExpected,
                    totalBytes = totalExpected,
                    message = "已安装就绪"
                ))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            _tasks.update {
                it + (spec.id to DownloadTaskState(
                    modelId = spec.id,
                    status = DownloadTaskState.Status.FAILED,
                    downloadedBytes = finishedBytesAcrossFiles,
                    totalBytes = totalExpected,
                    message = e.message ?: "下载失败"
                ))
            }
        } finally {
            jobs.remove(spec.id)
        }
    }

    private fun downloadSingleFileWithResume(
        url: String,
        partFile: File,
        expectedSize: Long,
        onProgress: (downloaded: Long, total: Long, speed: Long) -> Unit
    ) {
        val existingLen = if (partFile.exists()) partFile.length() else 0L
        val reqBuilder = Request.Builder().url(url).header("User-Agent", "MangaLens-Android/0.1")
        if (existingLen > 0) {
            reqBuilder.header("Range", "bytes=$existingLen-")
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                if (resp.code == 416 && expectedSize > 0 && existingLen >= expectedSize) {
                    return
                }
                error("HTTP ${resp.code}")
            }

            val body = resp.body ?: error("响应体为空")
            val isPartial = resp.code == 206
            val startPos = if (isPartial) existingLen else 0L
            val contentLen = body.contentLength()
            val totalLen = if (contentLen > 0) startPos + contentLen else expectedSize

            RandomAccessFile(partFile, "rw").use { raf ->
                if (!isPartial) raf.setLength(0L)
                raf.seek(startPos)

                val buf = ByteArray(1024 * 64)
                var written = startPos
                var lastReportTime = System.currentTimeMillis()
                var bytesSinceReport = 0L

                body.byteStream().use { ins ->
                    while (true) {
                        val read = ins.read(buf)
                        if (read == -1) break
                        raf.write(buf, 0, read)
                        written += read
                        bytesSinceReport += read

                        val now = System.currentTimeMillis()
                        val dt = now - lastReportTime
                        if (dt >= 250L) {
                            val speed = bytesSinceReport * 1000L / dt
                            onProgress(written, totalLen, speed)
                            lastReportTime = now
                            bytesSinceReport = 0L
                        }
                    }
                }
                onProgress(written, maxOf(totalLen, written), 0L)
            }
        }
    }

    companion object {
        private const val TAG = "ModelDownloader"
    }
}
