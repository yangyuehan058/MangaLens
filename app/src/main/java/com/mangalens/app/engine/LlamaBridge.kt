package com.mangalens.app.engine

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

data class LlamaGenStats(
    val loadMs: Long = 0,
    val prefillMs: Long = 0,
    val decodeMs: Long = 0,
    val promptTok: Int = 0,
    val genTok: Int = 0,
    val tps: Float = 0f,
    val stopReason: String = "",
    val backend: String = "",
    val threads: Int = 0,
    val threadsBatch: Int = 0
)

/**
 * Thread-safe JNI wrapper around llama.cpp with runtime ARM64 SIMD backend loading,
 * separate decode/prefill thread counts, live telemetry, and automatic idle unloading.
 */
object LlamaBridge {
    init {
        // Shared-library builds (arm64-v8a dynamic CPU variants) expose these libraries;
        // ignore missing names on static x86_64 emulator builds.
        runCatching { System.loadLibrary("ggml-base") }
        runCatching { System.loadLibrary("ggml") }
        runCatching { System.loadLibrary("llama") }
        System.loadLibrary("mangalens_llama")
    }

    private external fun nativeInitBackend(libDir: String)
    private external fun nativeLoadModel(path: String, nCtx: Int, nThreads: Int, nThreadsBatch: Int): Boolean
    private external fun nativeUnloadModel()
    private external fun nativeIsLoaded(): Boolean
    private external fun nativeGetModelInfoJson(): String
    private external fun nativeGetLastStatsJson(): String
    private external fun nativeGetChatTemplate(): String
    private external fun nativeRequestCancel()
    private external fun nativeApplyChatTemplate(system: String, user: String): String
    private external fun nativeGenerate(
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        addBos: Boolean,
        stopWords: Array<String>
    ): String

    private val mutex = Mutex()
    private val inited = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var idleJob: Job? = null

    @Volatile
    var loadedModelPath: String? = null
        private set

    @Volatile
    private var loadedCtx: Int = 0

    @Volatile
    private var loadedThreads: Int = 0

    @Volatile
    private var loadedThreadsBatch: Int = 0

    fun init(context: Context) {
        if (inited.compareAndSet(false, true)) {
            val libDir = context.applicationInfo.nativeLibraryDir.orEmpty()
            runCatching { nativeInitBackend(libDir) }
                .onFailure { Log.w(TAG, "nativeInitBackend failed: ${it.message}") }
        }
    }

    fun isLoaded(): Boolean = runCatching { nativeIsLoaded() }.getOrDefault(false)

    fun modelInfoJson(): String = runCatching { nativeGetModelInfoJson() }.getOrDefault("{}")

    fun lastStats(): LlamaGenStats = runCatching {
        val raw = nativeGetLastStatsJson()
        if (raw.isBlank() || raw == "{}") return@runCatching LlamaGenStats()
        val obj = JSONObject(raw)
        LlamaGenStats(
            loadMs = obj.optLong("loadMs", 0L),
            prefillMs = obj.optLong("prefillMs", 0L),
            decodeMs = obj.optLong("decodeMs", 0L),
            promptTok = obj.optInt("promptTok", 0),
            genTok = obj.optInt("genTok", 0),
            tps = obj.optDouble("tps", 0.0).toFloat(),
            stopReason = obj.optString("stopReason", ""),
            backend = obj.optString("backend", ""),
            threads = obj.optInt("threads", 0),
            threadsBatch = obj.optInt("threadsBatch", 0)
        )
    }.getOrDefault(LlamaGenStats())

    fun getChatTemplate(): String = runCatching { nativeGetChatTemplate() }.getOrDefault("")

    fun cancelCurrent() {
        runCatching { nativeRequestCancel() }
    }

    suspend fun ensureLoaded(
        modelFile: File,
        nCtx: Int = 2048,
        nThreads: Int = 4,
        nThreadsBatch: Int = nThreads,
        idleUnloadMinutes: Int = 10
    ): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!modelFile.exists()) {
                Log.e(TAG, "Model file does not exist: ${modelFile.absolutePath}")
                return@withLock false
            }
            if (isLoaded() &&
                loadedModelPath == modelFile.absolutePath &&
                loadedCtx == nCtx &&
                loadedThreads == nThreads &&
                loadedThreadsBatch == nThreadsBatch
            ) {
                scheduleIdleUnload(idleUnloadMinutes)
                return@withLock true
            }
            Log.i(TAG, "Loading GGUF: ${modelFile.absolutePath} (ctx=$nCtx, threads=$nThreads/$nThreadsBatch)")
            val ok = nativeLoadModel(modelFile.absolutePath, nCtx, nThreads, nThreadsBatch)
            loadedModelPath = if (ok) modelFile.absolutePath else null
            loadedCtx = if (ok) nCtx else 0
            loadedThreads = if (ok) nThreads else 0
            loadedThreadsBatch = if (ok) nThreadsBatch else 0
            if (ok) scheduleIdleUnload(idleUnloadMinutes)
            ok
        }
    }

    suspend fun generate(
        systemPrompt: String,
        userPrompt: String,
        rawPromptBuilder: ((template: String) -> Pair<String, Boolean>)? = null,
        maxTokens: Int = 512,
        temperature: Float = 0.0f,
        stopWords: Array<String> = emptyArray(),
        idleUnloadMinutes: Int = 10
    ): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!isLoaded()) return@withLock ""
            val template = nativeGetChatTemplate()
            val (finalPrompt, addBos) = if (rawPromptBuilder != null) {
                rawPromptBuilder(template)
            } else {
                val templated = nativeApplyChatTemplate(systemPrompt, userPrompt)
                if (templated.isNotEmpty()) templated to false else userPrompt to true
            }
            val result = nativeGenerate(finalPrompt, maxTokens, temperature, addBos, stopWords)
            scheduleIdleUnload(idleUnloadMinutes)
            result
        }
    }

    suspend fun unload() = withContext(Dispatchers.IO) {
        idleJob?.cancel()
        mutex.withLock {
            nativeUnloadModel()
            loadedModelPath = null
            loadedCtx = 0
            loadedThreads = 0
            loadedThreadsBatch = 0
        }
    }

    private fun scheduleIdleUnload(minutes: Int) {
        idleJob?.cancel()
        if (minutes <= 0) return
        idleJob = scope.launch {
            delay(minutes * 60_000L)
            mutex.withLock {
                if (isLoaded()) {
                    Log.i(TAG, "Idle timeout ($minutes min) reached; unloading GGUF to free RAM")
                    nativeUnloadModel()
                    loadedModelPath = null
                    loadedCtx = 0
                    loadedThreads = 0
                    loadedThreadsBatch = 0
                }
            }
        }
    }

    private const val TAG = "LlamaBridge"
}
