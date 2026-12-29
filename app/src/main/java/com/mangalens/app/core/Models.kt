package com.mangalens.app.core

import android.graphics.Bitmap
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
    val hyStyleDirectiveEn: String,
    val anchorZh: String,
    val anchorEn: String,
    val minDynamicTemp: Float
) {
    NATURAL(
        displayName = "日常口语",
        shortName = "日常",
        description = "简洁自然的现代口语，少机翻味（全语种默认）",
        hyStyleDirective = "自然简洁的日常口语，去掉多余的“的/地/我的/你的”，保持原句信息完整",
        hyStyleDirectiveEn = "natural, concise conversational comic dialogue without stiff literal phrasing",
        anchorZh = "别磨蹭了，再不走真要迟到了！",
        anchorEn = "Quit stalling, we're gonna be late!",
        minDynamicTemp = 0.22f
    ),
    INTENSE_DRAMA(
        displayName = "直白张力",
        shortName = "直白张力",
        description = "直白呈现强情绪、停顿与冲突张力，不弱化不粉饰",
        hyStyleDirective = "保持台词原本的强情绪、停顿（如“……”）与戏剧张力，措辞直白有力，不刻意委婉弱化",
        hyStyleDirectiveEn = "preserve raw emotional intensity, pauses, and dramatic tension directly without softening or euphemizing",
        anchorZh = "别……别再这样盯着我看了。",
        anchorEn = "Stop... don't look at me like that.",
        minDynamicTemp = 0.28f
    ),
    ROMANCE(
        displayName = "恋爱细腻",
        shortName = "恋爱",
        description = "细腻柔和的情感口吻，保留停顿与心意起伏",
        hyStyleDirective = "细腻柔和的情感口吻，停顿与句尾轻柔自然，保留原有暧昧或情绪起伏",
        hyStyleDirectiveEn = "soft, affectionate romance dialogue with gentle cadence and natural pauses",
        anchorZh = "笨蛋，那种话……别突然贴这么近说嘛。",
        anchorEn = "Idiot... don't say stuff like that so close.",
        minDynamicTemp = 0.28f
    ),
    ACTION(
        displayName = "热血战斗",
        shortName = "热血",
        description = "短促有力、气势强、删去拖沓虚词",
        hyStyleDirective = "短促有力的战斗/冲突台词，动词干脆利落，保留压迫感与节奏，删去拖沓虚词",
        hyStyleDirectiveEn = "short, punchy high-energy action lines with dramatic impact and zero filler",
        anchorZh = "少废话！现在就给我滚出来！",
        anchorEn = "Enough talk! Get out here now!",
        minDynamicTemp = 0.24f
    ),
    HUMOR(
        displayName = "搞笑吐槽",
        shortName = "吐槽",
        description = "节奏轻快鲜活，保留原有反差与笑点",
        hyStyleDirective = "轻快鲜活的幽默吐槽口吻，节奏利落，保留原文反差与笑点（不胡乱加梗或改写原意）",
        hyStyleDirectiveEn = "witty, lively comedy banter with crisp timing without inventing new jokes",
        anchorZh = "不是吧，你真打算这么硬上啊？",
        anchorEn = "No way, you're seriously rushing in like that?",
        minDynamicTemp = 0.30f
    ),
    FANTASY(
        displayName = "奇幻古风",
        shortName = "奇幻",
        description = "庄重典雅、沉稳克制、贴合正剧氛围",
        hyStyleDirective = "庄重典雅的正剧/奇幻口吻，措辞沉稳克制，恰当体现原有尊卑与正式感",
        hyStyleDirectiveEn = "refined fantasy drama register preserving noble tone and formal cadence",
        anchorZh = "请先留步，此事干系重大，不可轻举妄动。",
        anchorEn = "Hold on. This matter bears grave consequence.",
        minDynamicTemp = 0.20f
    );

    companion object {
        fun fromLegacyName(name: String?): TranslationStyle = when (name) {
            "MANHWA_DRAMA" -> INTENSE_DRAMA
            null -> NATURAL
            else -> runCatching { valueOf(name) }.getOrDefault(NATURAL)
        }
    }
}

enum class RegisterTag(
    val label: String,
    val directiveZh: String,
    val directiveEn: String
) {
    FAITHFUL_ORIGINAL(
        label = "贴合原作语感",
        directiveZh = "只贴合原文句长、停顿与原有语气，不套用模板词或擅自加戏",
        directiveEn = "stay faithful to source sentence cadence, pauses, and tone without stock phrasing"
    ),
    KEEP_HONORIFICS(
        label = "保留原称谓",
        directiveZh = "保留原作称呼、头衔与关系称谓，不随意抹平或替换",
        directiveEn = "preserve original titles, honorifics, and relational forms of address"
    ),
    POLITE_FORMAL(
        label = "正式 / 礼貌",
        directiveZh = "用词偏向礼貌、客气与正式距离感",
        directiveEn = "lean toward polite, respectful, and formal distance"
    ),
    CASUAL_PLAIN(
        label = "熟人 / 口语",
        directiveZh = "用词偏向平辈、随性、直白口语",
        directiveEn = "lean toward relaxed, direct casual speech among peers"
    ),
    RESTRAINED_COOL(
        label = "冷淡克制",
        directiveZh = "句式简短克制，减少多余感叹号与语气词",
        directiveEn = "keep lines terse, cool, and restrained without extra exclamations or particles"
    ),
    DIRECT_INTENSE(
        label = "直白张力不弱化",
        directiveZh = "直白保留原有情绪强度与冲突张力，不刻意弱化",
        directiveEn = "preserve raw emotional intensity and tension directly without softening"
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
    val tier: TranslationTier = TranslationTier.DRAFT,
    val maskRect: RectF? = null,
    val innerTextRect: RectF? = null,
    val maskBitmap: Bitmap? = null,
    /** Normalized [leftFrac, rightFrac] pairs across vertical bands of maskRect for contour-aware lettering. */
    val shapeProfile: FloatArray? = null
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
    val cpuBackend: String = "",
    val contextCount: Int = 0,
    val glossaryCount: Int = 0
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
    val translationStyle: TranslationStyle = TranslationStyle.NATURAL,
    val registerTags: List<String> = emptyList(),
    val roleToneNote: String = "",
    val enableContextMemory: Boolean = true,
    val useStyleAnchor: Boolean = false,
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
