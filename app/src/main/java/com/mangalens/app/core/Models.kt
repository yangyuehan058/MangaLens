package com.mangalens.app.core

import android.graphics.RectF
import kotlinx.serialization.Serializable

enum class Lang(
    val code: String,
    val displayName: String,
    val chineseName: String,
    val englishName: String
) {
    AUTO("auto", "自动识别", "自动识别", "auto-detected"),
    ZH_HANS("zh-Hans", "简体中文", "简体中文", "Simplified Chinese"),
    ZH_HANT("zh-Hant", "繁體中文", "繁体中文", "Traditional Chinese"),
    JA("ja", "日本語", "日语", "Japanese"),
    KO("ko", "한국어", "韩语", "Korean"),
    EN("en", "English", "英语", "English"),
    FR("fr", "Français", "法语", "French"),
    ES("es", "Español", "西班牙语", "Spanish");

    companion object {
        fun fromCode(code: String): Lang =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: AUTO
    }
}

enum class ComicMode(
    val displayName: String,
    val shortName: String,
    val defaultSourceLang: Lang,
    val preferVerticalTarget: Boolean
) {
    MANGA_JP("日漫模式 (右上→左下)", "日漫", Lang.JA, true),
    WEBTOON_KR("韩漫条漫 (上→下)", "韩漫", Lang.KO, false),
    COMIC_EN("英漫/美漫 (左上→右下)", "英漫", Lang.EN, false)
}

enum class LayoutStyle(val displayName: String) {
    AUTO("智能贴合"),
    VERTICAL("中文竖排"),
    HORIZONTAL("统一横排")
}

enum class FreeTextStyle(val displayName: String) {
    FROSTED_PILL("磨砂底丸"),
    OUTLINE_TEXT("描边无底")
}

enum class ThemeMode(val displayName: String) {
    SYSTEM("跟随系统"),
    LIGHT("纸感浅色"),
    DARK("炭墨深色")
}

enum class TranslationRunMode(
    val displayName: String,
    val shortName: String,
    val description: String
) {
    SINGLE(
        displayName = "单模型模式",
        shortName = "单模型",
        description = "按「模型」页设为默认的单个模型运行（极速或精译）"
    ),
    DUAL_PARALLEL(
        displayName = "粗译 → 精译并行",
        shortName = "双轨并行",
        description = "先 1–2 秒出极速粗译，后台同步跑大模型精译；不顺眼点「精 ✓」零等待切换"
    )
}

enum class TranslationTier {
    DRAFT,
    REFINED
}

enum class DownloadRoute(
    val displayName: String,
    val shortName: String,
    val regionTag: String,
    val description: String
) {
    AUTO(
        displayName = "自动优选（国内优先）",
        shortName = "自动优选",
        regionTag = "cn",
        description = "优先走 ModelScope 国内直连，失败自动切换 HF-Mirror / 官方源"
    ),
    CN_MODELSCOPE(
        displayName = "ModelScope 魔搭",
        shortName = "魔搭国内",
        regionTag = "cn",
        description = "阿里云大陆 CDN 直连，支持断点续传，国内网络首选"
    ),
    CN_HFMIRROR(
        displayName = "HF-Mirror 镜像",
        shortName = "HF 镜像",
        regionTag = "cn_mirror",
        description = "HuggingFace 国内镜像站，适合作为魔搭备用线路"
    ),
    GLOBAL_HF(
        displayName = "HuggingFace 官方",
        shortName = "HF 官方",
        regionTag = "global",
        description = "官方全球源，适合海外网络或已配置代理的环境"
    )
}

enum class TranslationStyle(
    val displayName: String,
    val shortName: String,
    val description: String,
    val hyStyleDirective: String,
    val hyStyleDirectiveEn: String
) {
    NATURAL(
        displayName = "日常口语",
        shortName = "日常",
        description = "通用漫画自然对白，少机翻味",
        hyStyleDirective = "极其自然地道的现代中文漫画口语对白，善用语气词与省略，贴合角色说话节奏，禁止生硬直译和书面腔",
        hyStyleDirectiveEn = "natural, colloquial modern comic dialogue with realistic phrasing, never stiff or literal"
    ),
    MANHWA_DRAMA(
        displayName = "韩漫张力",
        shortName = "韩漫张力",
        description = "保留平/敬语称谓与直白强情绪，忠实不弱化",
        hyStyleDirective = "成熟韩漫汉化组风格：准确还原韩语平语与敬语关系及称谓（如欧巴/前辈/哥/姐/你/您），情感张力充沛、喘息与停顿自然，忠实保留原文直白强烈的情绪与成人戏剧语气，不弱化不改写不文绉绉",
        hyStyleDirectiveEn = "authentic Korean manhwa localization preserving honorifics, hierarchy, raw emotional tension, pauses, and direct tone faithfully without softening"
    ),
    ROMANCE(
        displayName = "恋爱细腻",
        shortName = "恋爱",
        description = "强调暧昧情绪、撒娇停顿与心境起伏",
        hyStyleDirective = "细腻有氛围感的恋爱漫画汉化风格，贴合人物心境与情绪起伏，语气自然亲昵、保留暧昧停顿和感叹尾音，避免死板直译",
        hyStyleDirectiveEn = "expressive, nuanced romance comic dialogue capturing subtle emotion, pauses, intimacy, and natural tone"
    ),
    ACTION(
        displayName = "热血战斗",
        shortName = "热血",
        description = "短促有力、节奏炸裂、有气势",
        hyStyleDirective = "热血动作漫画风格，句式短促有力、节奏干脆利落，呐喊、嘲讽与威胁台词富有气势和压迫感",
        hyStyleDirectiveEn = "punchy, high-energy action comic dialogue with crisp rhythm and dramatic impact"
    ),
    HUMOR(
        displayName = "搞笑吐槽",
        shortName = "吐槽",
        description = "节奏轻快、接地气、接梗自然",
        hyStyleDirective = "轻松鲜活的吐槽漫画风格，用词接地气、节奏跳脱，自然传达日常调侃与喜剧反差",
        hyStyleDirectiveEn = "witty, lively comedy comic dialogue with natural casual banter"
    ),
    FANTASY(
        displayName = "奇幻古风",
        shortName = "奇幻",
        description = "典雅稳重、区分主从与贵族敬称",
        hyStyleDirective = "奇幻正剧/古风漫画风格，用词典雅稳重，严格区分贵族敬称与平民口吻，富有叙事张力",
        hyStyleDirectiveEn = "refined fantasy drama comic dialogue maintaining noble honorifics and atmospheric tone"
    )
}

data class ContextPair(
    val source: String,
    val target: String
)

enum class RegionKind(val classId: Int) {
    BUBBLE(0),
    TEXT_BUBBLE(1),
    TEXT_FREE(2)
}

data class DetectedRegion(
    val kind: RegionKind,
    val box: RectF,
    val score: Float
)

data class BubbleItem(
    val id: Int,
    val textBox: RectF,
    val bubbleBox: RectF?,
    val isFreeText: Boolean,
    val detectionScore: Float
)

data class OcrLine(
    val box: RectF,
    val text: String,
    val confidence: Float,
    val isVertical: Boolean
)

data class OcrItem(
    val bubble: BubbleItem,
    val text: String,
    val confidence: Float,
    val isVerticalSource: Boolean,
    val lines: List<OcrLine> = emptyList()
)

data class BgSample(
    val color: Int,
    val luminance: Float,
    val colorStdDev: Float,
    val isSolidClean: Boolean
)

data class TranslatedBubble(
    val id: Int,
    val textBox: RectF,
    val bubbleBox: RectF?,
    val isFreeText: Boolean,
    val isVerticalSource: Boolean,
    val sourceText: String,
    val translatedText: String,
    val ocrConfidence: Float,
    val bgSample: BgSample,
    val draftText: String = translatedText,
    val refinedText: String? = null,
    val tier: TranslationTier = TranslationTier.DRAFT
)

data class PipelineTiming(
    val detectMs: Long = 0,
    val ocrMs: Long = 0,
    val translateMs: Long = 0,
    val totalMs: Long = 0,
    val bubbleCount: Int = 0,
    val modelName: String = "",
    val loadMs: Long = 0,
    val prefillMs: Long = 0,
    val decodeMs: Long = 0,
    val promptTok: Int = 0,
    val genTok: Int = 0,
    val decodeTps: Float = 0f,
    val stopReason: String = "",
    val cpuBackend: String = ""
)

data class PreparedPageContext(
    val sessionId: Long,
    val ocrItems: List<OcrItem>,
    val bgSamples: Map<Int, BgSample>,
    val baseBubbles: List<TranslatedBubble>,
    val baseTiming: PipelineTiming,
    val detectedScriptHint: Lang
)

data class PipelineResult(
    val bubbles: List<TranslatedBubble>,
    val timing: PipelineTiming,
    val warning: String? = null,
    val preparedForRefine: PreparedPageContext? = null
)

@Serializable
data class GlossaryEntry(
    val source: String,
    val target: String
)

@Serializable
data class SeriesProfile(
    val id: String,
    val name: String,
    val comicMode: ComicMode = ComicMode.WEBTOON_KR,
    val translationStyle: TranslationStyle = TranslationStyle.MANHWA_DRAMA,
    val roleToneNote: String = "",
    val glossary: List<GlossaryEntry> = emptyList()
)

@Serializable
data class DownloadSource(
    val name: String,
    val region: String,
    val url: String
)

@Serializable
data class ModelDownloadFile(
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String? = null,
    val sources: List<DownloadSource>
)

@Serializable
data class ModelSpec(
    val id: String,
    val category: String, // "translation_llm" | "ocr_pack"
    val displayName: String,
    val badge: String = "",
    val description: String = "",
    val engine: String,
    val format: String,
    val quantization: String = "",
    val fileName: String,
    val sizeBytes: Long,
    val minRamMB: Int = 4096,
    val recommendedRamMB: Int = 6144,
    val supportedSourceLangs: List<String> = emptyList(),
    val supportedTargetLangs: List<String> = emptyList(),
    val capabilities: List<String> = emptyList(),
    val promptAdapterId: String = "hymt3_v1",
    val license: String = "",
    val downloadFiles: List<ModelDownloadFile> = emptyList(),
    val isLocalImported: Boolean = false,
    val isBuiltin: Boolean = false,
    val comingSoon: Boolean = false
)

@Serializable
data class ModelsManifest(
    val schemaVersion: Int,
    val updatedAt: String = "",
    val models: List<ModelSpec>
)
