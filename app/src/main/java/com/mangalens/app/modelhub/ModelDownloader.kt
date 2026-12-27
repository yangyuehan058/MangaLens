package com.mangalens.app.modelhub

import android.content.Context
import android.os.StatFs
import android.util.Log
import com.mangalens.app.BuildConfig
import com.mangalens.app.core.DownloadRoute
import com.mangalens.app.core.DownloadSource
import com.mangalens.app.core.ModelSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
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
 * Resumable HTTP Range downloader with user-selectable route priority
 * (ModelScope CN direct / HF-Mirror CN / HuggingFace global), per-source retry,
 * HTML error-page rejection, SHA-256 verification, and atomic `.part` -> final swap.
 */
class ModelDownloader(
    private val context: Context,
    private val registry: ModelRegistry
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = mutableMapOf<String, Job>()

    private val _tasks = MutableStateFlow<Map<String, DownloadTaskState>>(emptyMap())
    val tasks: StateFlow<Map<String, DownloadTaskState>> = _tasks.asStateFlow()

    // Keyed by DownloadRoute: latency in ms (>= 0) or -1L for unreachable/timeout
    private val _routeLatencies = MutableStateFlow<Map<DownloadRoute, Long>>(emptyMap())
    val routeLatencies: StateFlow<Map<DownloadRoute, Long>> = _routeLatencies.asStateFlow()

    private val _isProbingRoutes = MutableStateFlow(false)
    val isProbingRoutes: StateFlow<Boolean> = _isProbingRoutes.asStateFlow()

    fun startDownload(spec: ModelSpec, preferredRoute: DownloadRoute = DownloadRoute.AUTO) {
        if (spec.isBuiltin || spec.comingSoon) return
        if (jobs[spec.id]?.isActive == true) return
        val job = scope.launch {
            runDownload(spec, preferredRoute)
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

    fun probeRoutes() {
        if (_isProbingRoutes.value) return
        _isProbingRoutes.value = true
        scope.launch {
            try {
                val targets = listOf(
                    DownloadRoute.CN_MODELSCOPE to "https://modelscope.cn/models/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/master/inference.yml",
                    DownloadRoute.CN_HFMIRROR to "https://hf-mirror.com/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/main/inference.yml",
                    DownloadRoute.GLOBAL_HF to "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/main/inference.yml"
                )
                val results = targets.map { (route, url) ->
                    async {
                        val t0 = System.currentTimeMillis()
                        val latency = try {
                            val req = Request.Builder()
                                .url(url)
                                .header("User-Agent", userAgent())
                                .header("Range", "bytes=0-15")
                                .get()
                                .build()
                            probeClient.newCall(req).execute().use { resp ->
                                val ct = resp.header("Content-Type").orEmpty()
                                if ((resp.code == 200 || resp.code == 206) && !ct.contains("text/html", ignoreCase = true)) {
                                    (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                                } else -1L
                            }
                        } catch (_: Exception) {
                            -1L
                        }
                        route to latency
                    }
                }.awaitAll().toMap()
                _routeLatencies.value = results
            } finally {
                _isProbingRoutes.value = false
            }
        }
    }

    private fun orderSources(sources: List<DownloadSource>, route: DownloadRoute): List<DownloadSource> {
        val rank: (DownloadSource) -> Int = when (route) {
            DownloadRoute.AUTO, DownloadRoute.CN_MODELSCOPE -> { src ->
                when (src.region) {
                    "cn" -> 0
                    "cn_mirror" -> 1
                    else -> 2
                }
            }
            DownloadRoute.CN_HFMIRROR -> { src ->
                when (src.region) {
                    "cn_mirror" -> 0
                    "cn" -> 1
                    else -> 2
                }
            }
            DownloadRoute.GLOBAL_HF -> { src ->
                when (src.region) {
                    "global" -> 0
                    "cn_mirror" -> 1
                    else -> 2
                }
            }
        }
        return sources.sortedBy(rank)
    }

    private fun runDownload(spec: ModelSpec, preferredRoute: DownloadRoute) {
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
        var lastAttemptedSource = ""

        try {
            for (df in spec.downloadFiles) {
                val finalFile = File(dir, df.fileName)
                finalFile.parentFile?.mkdirs()
                if (finalFile.exists()) {
                    val validSize = if (df.sizeBytes > 0) finalFile.length() == df.sizeBytes else finalFile.length() > 256L
                    if (validSize) {
                        finishedBytesAcrossFiles += finalFile.length()
                        continue
                    } else {
                        Log.w(TAG, "Removing incomplete/corrupt existing file ${finalFile.name} (${finalFile.length()} != ${df.sizeBytes})")
                        finalFile.delete()
                    }
                }

                val partFile = File(dir, "${df.fileName}.part")
                partFile.parentFile?.mkdirs()
                if (partFile.exists() && df.sizeBytes > 0 && partFile.length() > df.sizeBytes) {
                    partFile.delete()
                }

                val orderedSources = orderSources(df.sources, preferredRoute)
                var fileDone = false
                var lastErr: Exception? = null

                for (src in orderedSources) {
                    lastAttemptedSource = src.name
                    var attemptsForSrc = 0
                    val maxAttempts = 2
                    while (attemptsForSrc < maxAttempts && !fileDone) {
                        attemptsForSrc++
                        try {
                            val label = if (attemptsForSrc > 1) "${src.name} · 重试" else src.name
                            _tasks.update {
                                it + (spec.id to DownloadTaskState(
                                    modelId = spec.id,
                                    status = DownloadTaskState.Status.DOWNLOADING,
                                    downloadedBytes = finishedBytesAcrossFiles + (if (partFile.exists()) partFile.length() else 0L),
                                    totalBytes = totalExpected,
                                    activeSourceName = label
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

                            if (!df.sha256.isNullOrBlank()) {
                                _tasks.update {
                                    it + (spec.id to DownloadTaskState(
                                        modelId = spec.id,
                                        status = DownloadTaskState.Status.VERIFYING,
                                        downloadedBytes = finishedBytesAcrossFiles + partFile.length(),
                                        totalBytes = totalExpected,
                                        activeSourceName = "校验 SHA-256…"
                                    ))
                                }
                                val actual = ModelRegistry.sha256(partFile)
                                if (!actual.equals(df.sha256, ignoreCase = true)) {
                                    partFile.delete()
                                    error("SHA-256 校验失败，已清理损坏分片")
                                }
                            }

                            if (!partFile.renameTo(finalFile)) {
                                partFile.copyTo(finalFile, overwrite = true)
                                partFile.delete()
                            }
                            finishedBytesAcrossFiles += finalFile.length()
                            fileDone = true
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: IOException) {
                            Log.w(TAG, "Source ${src.name} attempt $attemptsForSrc failed for ${df.fileName}: ${e.message}")
                            lastErr = e
                        } catch (e: Exception) {
                            Log.w(TAG, "Source ${src.name} failed for ${df.fileName}: ${e.message}")
                            lastErr = e
                            break // Non-IO errors (e.g. HTTP 404 / HTML / SHA mismatch) jump to next mirror immediately
                        }
                    }
                    if (fileDone) break
                }

                if (!fileDone) {
                    val detail = lastErr?.message ?: "网络不可达"
                    throw IllegalStateException("所有线路均失败（$detail），可切换上方下载线路或导入本地 .gguf")
                }
            }

            registry.refreshInstalled()
            _tasks.update {
                it + (spec.id to DownloadTaskState(
                    modelId = spec.id,
                    status = DownloadTaskState.Status.COMPLETED,
                    downloadedBytes = totalExpected,
                    totalBytes = totalExpected,
                    activeSourceName = lastAttemptedSource,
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
                    activeSourceName = lastAttemptedSource,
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
        val reqBuilder = Request.Builder().url(url).header("User-Agent", userAgent())
        if (existingLen > 0) {
            reqBuilder.header("Range", "bytes=$existingLen-")
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                if (resp.code == 416) {
                    if (expectedSize > 0 && existingLen == expectedSize) return
                    partFile.delete()
                }
                error("HTTP ${resp.code}")
            }

            val contentType = resp.header("Content-Type").orEmpty()
            if (contentType.contains("text/html", ignoreCase = true)) {
                error("线路返回了异常网页而非模型文件")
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

    private fun userAgent(): String = "MangaLens-Android/${BuildConfig.VERSION_NAME}"

    companion object {
        private const val TAG = "ModelDownloader"
    }
}
