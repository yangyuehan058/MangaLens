package com.mangalens.app.modelhub

import android.content.Context
import android.net.Uri
import android.util.Log
import com.mangalens.app.core.ModelSpec
import com.mangalens.app.core.ModelsManifest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

class ModelRegistry(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    val modelsRootDir: File = File(context.filesDir, "models").apply { mkdirs() }
    private val localCatalogFile = File(modelsRootDir, "local_imported.json")

    private val _catalog = MutableStateFlow<List<ModelSpec>>(emptyList())
    val catalog: StateFlow<List<ModelSpec>> = _catalog.asStateFlow()

    private val _installedIds = MutableStateFlow<Set<String>>(emptySet())
    val installedIds: StateFlow<Set<String>> = _installedIds.asStateFlow()

    init {
        reload()
    }

    fun reload() {
        val bundled = runCatching {
            val raw = context.assets.open("models_manifest.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            json.decodeFromString<ModelsManifest>(raw).models
        }.onFailure {
            Log.e(TAG, "Failed to read models_manifest.json", it)
        }.getOrDefault(emptyList())

        val imported = runCatching {
            if (!localCatalogFile.exists()) emptyList()
            else json.decodeFromString<List<ModelSpec>>(localCatalogFile.readText(Charsets.UTF_8))
        }.getOrDefault(emptyList())

        val all = bundled + imported
        _catalog.value = all
        refreshInstalled(all)
    }

    fun refreshInstalled(specs: List<ModelSpec> = _catalog.value) {
        val set = mutableSetOf<String>()
        for (spec in specs) {
            if (isInstalled(spec)) set.add(spec.id)
        }
        _installedIds.value = set
    }

    fun modelDir(spec: ModelSpec): File = File(modelsRootDir, spec.id)

    fun getInstalledModelFile(spec: ModelSpec): File? {
        val dir = modelDir(spec)
        val primary = File(dir, spec.fileName)
        if (primary.exists() && primary.length() > 1024L) return primary
        // Fallback: allow adb push directly into models/<fileName> for quick dev testing
        val direct = File(modelsRootDir, spec.fileName)
        if (direct.exists() && direct.length() > 1024L) return direct
        return null
    }

    fun isInstalled(spec: ModelSpec): Boolean {
        if (spec.isBuiltin) return true
        if (spec.comingSoon) return false
        if (spec.category == "translation_llm" && spec.engine == "llama_cpp") {
            return getInstalledModelFile(spec) != null
        }
        if (spec.downloadFiles.isEmpty()) return false
        val dir = modelDir(spec)
        return spec.downloadFiles.all { df ->
            val f = File(dir, df.fileName)
            f.exists() && (if (df.sizeBytes > 0) f.length() == df.sizeBytes else f.length() > 256L)
        }
    }

    fun getActiveLlmSpec(preferredId: String): ModelSpec? {
        val llms = _catalog.value.filter { it.category == "translation_llm" }
        val preferred = llms.firstOrNull { it.id == preferredId && isInstalled(it) }
        if (preferred != null) return preferred
        // Prefer an installed GGUF LLM before falling back to NMT so single-model mode never silently degrades quality
        return llms.firstOrNull { it.engine == "llama_cpp" && isInstalled(it) }
            ?: llms.firstOrNull { isInstalled(it) }
    }

    fun getInstalledGgufSpec(): ModelSpec? =
        _catalog.value.firstOrNull { it.category == "translation_llm" && it.engine == "llama_cpp" && isInstalled(it) }

    fun getInstalledFastSpec(preferredId: String): ModelSpec? {
        val fasts = _catalog.value.filter { it.category == "translation_llm" && it.engine == "onnx_nmt" }
        return fasts.firstOrNull { it.id == preferredId && isInstalled(it) } ?: fasts.firstOrNull { isInstalled(it) }
    }

    fun getInstalledRefinedSpec(preferredId: String): ModelSpec? {
        val refineds = _catalog.value.filter { it.category == "translation_llm" && it.engine == "llama_cpp" }
        return refineds.firstOrNull { it.id == preferredId && isInstalled(it) } ?: refineds.firstOrNull { isInstalled(it) }
    }

    fun isDualTrackReady(fastId: String, refinedId: String): Boolean =
        getInstalledFastSpec(fastId) != null && getInstalledRefinedSpec(refinedId) != null

    fun installedSizeBytes(): Long {
        return modelsRootDir.walkTopDown()
            .filter { it.isFile && !it.name.endsWith(".part") }
            .sumOf { it.length() }
    }

    fun uninstall(spec: ModelSpec): Boolean {
        if (spec.isBuiltin) return false
        val dir = modelDir(spec)
        val ok = if (dir.exists()) dir.deleteRecursively() else true
        val direct = File(modelsRootDir, spec.fileName)
        if (direct.exists()) direct.delete()

        if (spec.isLocalImported) {
            val imported = _catalog.value.filter { it.isLocalImported && it.id != spec.id }
            localCatalogFile.writeText(json.encodeToString(imported), Charsets.UTF_8)
        }
        reload()
        return ok
    }

    /**
     * Allows power users to import any local .gguf file directly from Android storage.
     */
    fun importLocalGguf(uri: Uri, displayName: String, adapterId: String): Result<ModelSpec> = runCatching {
        val cleanName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_").let {
            if (it.endsWith(".gguf", ignoreCase = true)) it else "$it.gguf"
        }
        val id = "local-${System.currentTimeMillis()}"
        val destDir = File(modelsRootDir, id).apply { mkdirs() }
        val destFile = File(destDir, cleanName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(destFile).use { output -> input.copyTo(output) }
        } ?: error("无法读取所选文件")

        if (destFile.length() < 1024 * 1024) {
            destDir.deleteRecursively()
            error("文件体积过小，不像有效的 GGUF 模型")
        }

        val spec = ModelSpec(
            id = id,
            category = "translation_llm",
            displayName = cleanName.removeSuffix(".gguf"),
            badge = "本地导入",
            description = "用户手动导入的 GGUF 离线翻译模型",
            engine = "llama_cpp",
            format = "gguf",
            quantization = "LOCAL",
            fileName = cleanName,
            sizeBytes = destFile.length(),
            minRamMB = 4096,
            recommendedRamMB = 6144,
            supportedSourceLangs = listOf("ja", "ko", "en", "zh-Hans", "fr", "es"),
            supportedTargetLangs = listOf("zh-Hans", "zh-Hant", "en", "ja", "ko", "fr", "es"),
            capabilities = listOf("batch_numbering", "glossary"),
            promptAdapterId = adapterId,
            license = "User provided",
            isLocalImported = true
        )

        val imported = _catalog.value.filter { it.isLocalImported } + spec
        localCatalogFile.writeText(json.encodeToString(imported), Charsets.UTF_8)
        reload()
        spec
    }

    companion object {
        private const val TAG = "ModelRegistry"

        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { ins ->
                val buf = ByteArray(1024 * 64)
                while (true) {
                    val read = ins.read(buf)
                    if (read <= 0) break
                    md.update(buf, 0, read)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
