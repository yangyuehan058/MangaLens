package com.mangalens.app.engine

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
import java.io.File

/**
 * Thread-safe JNI wrapper around llama.cpp with automatic idle unloading
 * to prevent Android LMK from killing the background overlay service.
 */
object LlamaBridge {
    init {
        System.loadLibrary("mangalens_llama")
    }

    private external fun nativeLoadModel(path: String, nCtx: Int, nThreads: Int): Boolean
    private external fun nativeUnloadModel()
    private external fun nativeIsLoaded(): Boolean
    private external fun nativeGetModelInfoJson(): String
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var idleJob: Job? = null

    @Volatile
    var loadedModelPath: String? = null
        private set

    @Volatile
    private var loadedCtx: Int = 0

    fun isLoaded(): Boolean = runCatching { nativeIsLoaded() }.getOrDefault(false)

    fun modelInfoJson(): String = runCatching { nativeGetModelInfoJson() }.getOrDefault("{}")

    fun getChatTemplate(): String = runCatching { nativeGetChatTemplate() }.getOrDefault("")

    fun cancelCurrent() {
        runCatching { nativeRequestCancel() }
    }

    suspend fun ensureLoaded(
        modelFile: File,
        nCtx: Int = 2048,
        nThreads: Int = 4,
        idleUnloadMinutes: Int = 5
    ): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!modelFile.exists()) {
                Log.e(TAG, "Model file does not exist: ${modelFile.absolutePath}")
                return@withLock false
            }
            if (isLoaded() && loadedModelPath == modelFile.absolutePath && loadedCtx == nCtx) {
                scheduleIdleUnload(idleUnloadMinutes)
                return@withLock true
            }
            Log.i(TAG, "Loading GGUF: ${modelFile.absolutePath} (ctx=$nCtx, threads=$nThreads)")
            val ok = nativeLoadModel(modelFile.absolutePath, nCtx, nThreads)
            loadedModelPath = if (ok) modelFile.absolutePath else null
            loadedCtx = if (ok) nCtx else 0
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
        idleUnloadMinutes: Int = 5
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
                }
            }
        }
    }

    private const val TAG = "LlamaBridge"
}
