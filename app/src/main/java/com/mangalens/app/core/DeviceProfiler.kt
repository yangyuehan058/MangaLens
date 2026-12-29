package com.mangalens.app.core

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import java.io.File

data class DeviceProfile(
    val totalRamMB: Long,
    val availableRamMB: Long,
    val freeStorageMB: Long,
    val cpuCores: Int,
    val primaryAbi: String
)

enum class FitLevel(val label: String) {
    RECOMMENDED("推荐"),
    SMOOTH("流畅"),
    TIGHT("内存偏紧"),
    NOT_RECOMMENDED("不建议")
}

object DeviceProfiler {
    fun inspect(context: Context): DeviceProfile {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val storageDir: File = context.filesDir
        val stat = StatFs(storageDir.absolutePath)
        val freeBytes = stat.availableBlocksLong * stat.blockSizeLong

        return DeviceProfile(
            totalRamMB = memInfo.totalMem / (1024 * 1024),
            availableRamMB = memInfo.availMem / (1024 * 1024),
            freeStorageMB = freeBytes / (1024 * 1024),
            cpuCores = Runtime.getRuntime().availableProcessors(),
            primaryAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        )
    }

    fun evaluateFit(profile: DeviceProfile, model: ModelSpec): FitLevel {
        if (model.category != "translation_llm" || model.engine == "onnx_nmt") {
            return if (profile.totalRamMB >= model.recommendedRamMB) FitLevel.RECOMMENDED else FitLevel.SMOOTH
        }
        val isFlagshipRam = profile.totalRamMB >= 11500L
        return when {
            model.id == "tx-hymt3-1.8b-q4km" && profile.totalRamMB >= model.recommendedRamMB -> FitLevel.RECOMMENDED
            isFlagshipRam && (model.id == "tx-translategemma-4b-q4km" || model.id == "tx-qwen3-4b-q4km" || model.id == "tx-galtransl-v4-4b-q5ks") -> FitLevel.RECOMMENDED
            profile.totalRamMB >= model.recommendedRamMB -> FitLevel.SMOOTH
            profile.totalRamMB >= model.minRamMB - 512 -> FitLevel.TIGHT
            else -> FitLevel.NOT_RECOMMENDED
        }
    }
}
