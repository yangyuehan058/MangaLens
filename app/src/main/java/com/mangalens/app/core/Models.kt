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
        description = "简洁自然的现代口语，少机翻味",
        hyStyleDirective = "自然口语短句，去掉多余的“的/地/我的/你的”，常用“吧/啊/呢”",
        hyStyleDirectiveEn = "natural, concise casual comic dialogue without stiff literal phrasing",
        anchorZh = "别磨蹭了，再不走真要迟到了！",
        anchorEn = "Quit stalling, we're gonna be late!",
        minDynamicTemp = 0.22f
    ),
    MANHWA_DRAMA(
        displayName = "韩漫张力",
        shortName = "韩漫张力",
        description = "保留平/敬语称谓与直白强情绪，忠实不弱化",
        hyStyleDirective = "成熟韩漫汉化组风格：严格保留平/敬语及称谓（欧巴/前辈/哥/姐/您），喘息停顿用“……”，直白保留强情绪与张力，绝不文绉绉弱化",
        hyStyleDirectiveEn = "mature Korean manhwa localization preserving honorifics, pauses, and raw direct emotional tension without softening",
        anchorZh = "前辈……别老是这样盯着我看啊。",
        anchorEn = "Sunbae... stop staring at me like that.",
        minDynamicTemp = 0.30f
    ),
    ROMANCE(
        displayName = "恋爱细腻",
        shortName = "恋爱",
        description = "语气轻柔亲昵、暧昧停顿感更强",
        hyStyleDirective = "细腻亲昵的恋爱口吻，句尾柔和（呢/呀/嘛），适当用“……”表现害羞、停顿与心意起伏",
        hyStyleDirectiveEn = "soft, affectionate romance dialogue with gentle particles and shy pauses",
        anchorZh = "笨蛋，那种话……别突然贴这么近说嘛。",
        anchorEn = "Idiot... don't say stuff like that so close.",
        minDynamicTemp = 0.30f
    ),
    ACTION(
        displayName = "热血战斗",
        shortName = "热血",
        description = "短促炸裂、气势强、删去拖沓虚词",
        hyStyleDirective = "极短促有力的热血战斗台词，动词干脆、多用感叹号与压迫感语气，删去啰嗦虚词",
        hyStyleDirectiveEn = "short, punchy high-energy action lines with dramatic impact and zero filler",
        anchorZh = "少废话！现在就给我滚出来！",
        anchorEn = "Enough talk! Get out here now!",
        minDynamicTemp = 0.26f
    ),
    HUMOR(
        displayName = "搞笑吐槽",
        shortName = "吐槽",
        description = "网感接地气、节奏轻快、反差感强",
        hyStyleDirective = "鲜活接地气的吐槽风格，节奏跳脱，自然用“不是吧/离谱/行吧/哥们/啥玩意”等日常调侃词（不胡乱加梗）",
        hyStyleDirectiveEn = "witty, lively comedy banter with crisp casual comedic timing",
        anchorZh = "不是吧兄弟，你真打算这么硬上啊？",
        anchorEn = "No way man, you're seriously rushing in like that?",
        minDynamicTemp = 0.34f
    ),
    FANTASY(
        displayName = "奇幻古风",
        shortName = "奇幻",
        description = "庄重典雅、区分尊卑与贵族敬称",
        hyStyleDirective = "半文半白的奇幻/古风正剧口吻，庄重典雅，使用“阁下/汝/在下/且慢/切莫/陛下”等恰当敬谦称谓",
        hyStyleDirectiveEn = "refined fantasy drama register preserving noble honorifics and formal cadence",
        anchorZh = "阁下且慢，此事干系重大，不可轻举妄动。",
        anchorEn = "Hold, my lord. This matter bears grave consequence.",
        minDynamicTemp = 0.20f
    )
}

enum class RegisterTag(
    val label: String,
    val directiveZh: String,
    val directiveEn: String
) {
    FAITHFUL_ORIGINAL(
        label = "贴合原作语感",
        directiveZh = "严格贴合原文句长、停顿节奏与原有语气，不套用固定模板词或擅自加戏",
        directiveEn = "stay strictly faithful to source sentence cadence, pauses, and tone without stock phrasing"
    ),
    KEEP_HONORIFICS(
        label = "保留原称谓",
        directiveZh = "保留原作称呼与敬称（如前辈/欧巴/哥/姐/君/桑/您）",
        directiveEn = "preserve original honorifics and forms of address"
    ),
    POLITE_FORMAL(
        label = "偏敬语/客气",
        directiveZh = "对话优先保留敬语、客气与尊卑距离（如您/请）",
        directiveEn = "use polite, respectful register and formal distance"
    ),
    CASUAL_PLAIN(
        label = "熟人平语",
        directiveZh = "熟人直白口语，不端着、不刻意客套",
        directiveEn = "use relaxed, direct casual speech among peers"
    ),
    RESTRAINED_COOL(
        label = "冷淡克制",
        directiveZh = "台词简短克制，克制感叹号与多余语气词",
        directiveEn = "keep lines terse, cool, and restrained without extra exclamations or particles"
    ),
    DIRECT_INTENSE(
        label = "直白张力不弱化",
        directiveZh = "直白保留原文的情绪强度、喘息停顿与冲突张力，不弱化改写",
        directiveEn = "preserve raw emotional intensity, pauses, and tension directly without softening"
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
    val maskBitmap: Bitmap? = null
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
    val translationStyle: TranslationStyle = TranslationStyle.MANHWA_DRAMA,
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
