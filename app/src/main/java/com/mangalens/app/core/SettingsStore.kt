package com.mangalens.app.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val comicMode: ComicMode = ComicMode.WEBTOON_KR,
    val sourceLang: Lang = Lang.AUTO,
    val targetLang: Lang = Lang.ZH_HANS,
    val translationStyle: TranslationStyle = TranslationStyle.MANHWA_DRAMA,
    val customStyleNote: String = "",
    val temperature: Float = 0.22f,
    val layoutStyle: LayoutStyle = LayoutStyle.AUTO,
    val freeTextStyle: FreeTextStyle = FreeTextStyle.FROSTED_PILL,
    val translateFreeText: Boolean = true,
    val autoClearOnScroll: Boolean = true,
    val autoTranslateOnScroll: Boolean = false,
    val dimIdleBall: Boolean = true,
    val showOriginalBorderHint: Boolean = false,
    val idleUnloadMinutes: Int = 5,
    val activeLlmModelId: String = "tx-hymt3-1.8b-q4km",
    val downloadRoute: DownloadRoute = DownloadRoute.AUTO,
    val llmThreads: Int = 4,
    val onboardingCompleted: Boolean = false,
    val glossary: List<GlossaryEntry> = emptyList()
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("mangalens_settings", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    val current: AppSettings
        get() = _state.value

    private fun load(): AppSettings {
        val themeMode = prefs.getString("theme_mode", ThemeMode.SYSTEM.name)
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.SYSTEM
        val mode = prefs.getString("comic_mode", ComicMode.WEBTOON_KR.name)
            ?.let { runCatching { ComicMode.valueOf(it) }.getOrNull() }
            ?: ComicMode.WEBTOON_KR
        val src = Lang.fromCode(prefs.getString("source_lang", Lang.AUTO.code) ?: Lang.AUTO.code)
        val tgt = Lang.fromCode(prefs.getString("target_lang", Lang.ZH_HANS.code) ?: Lang.ZH_HANS.code)
        val style = prefs.getString("translation_style", TranslationStyle.MANHWA_DRAMA.name)
            ?.let { runCatching { TranslationStyle.valueOf(it) }.getOrNull() }
            ?: TranslationStyle.MANHWA_DRAMA
        val layout = prefs.getString("layout_style", LayoutStyle.AUTO.name)
            ?.let { runCatching { LayoutStyle.valueOf(it) }.getOrNull() }
            ?: LayoutStyle.AUTO
        val freeTextStyle = prefs.getString("free_text_style", FreeTextStyle.FROSTED_PILL.name)
            ?.let { runCatching { FreeTextStyle.valueOf(it) }.getOrNull() }
            ?: FreeTextStyle.FROSTED_PILL
        val glossaryRaw = prefs.getString("glossary_json", "[]") ?: "[]"
        val glossary = runCatching { json.decodeFromString<List<GlossaryEntry>>(glossaryRaw) }
            .getOrDefault(emptyList())

        val downloadRoute = prefs.getString("download_route", DownloadRoute.AUTO.name)
            ?.let { runCatching { DownloadRoute.valueOf(it) }.getOrNull() }
            ?: DownloadRoute.AUTO

        val cores = Runtime.getRuntime().availableProcessors()
        val defaultThreads = if (cores >= 6) 4 else 2

        return AppSettings(
            themeMode = themeMode,
            comicMode = mode,
            sourceLang = src,
            targetLang = tgt,
            translationStyle = style,
            customStyleNote = prefs.getString("custom_style_note", "") ?: "",
            temperature = prefs.getFloat("llm_temp", 0.22f).coerceIn(0f, 0.7f),
            layoutStyle = layout,
            freeTextStyle = freeTextStyle,
            translateFreeText = prefs.getBoolean("translate_free_text", true),
            autoClearOnScroll = prefs.getBoolean("auto_clear_on_scroll", true),
            autoTranslateOnScroll = prefs.getBoolean("auto_translate_on_scroll", false),
            dimIdleBall = prefs.getBoolean("dim_idle_ball", true),
            showOriginalBorderHint = prefs.getBoolean("show_border_hint", false),
            idleUnloadMinutes = prefs.getInt("idle_unload_min", 5),
            activeLlmModelId = prefs.getString("active_llm_id", "tx-hymt3-1.8b-q4km") ?: "tx-hymt3-1.8b-q4km",
            downloadRoute = downloadRoute,
            llmThreads = prefs.getInt("llm_threads", defaultThreads),
            onboardingCompleted = prefs.getBoolean("onboarding_completed", false),
            glossary = glossary
        )
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_state.value)
        _state.value = next
        prefs.edit()
            .putString("theme_mode", next.themeMode.name)
            .putString("comic_mode", next.comicMode.name)
            .putString("source_lang", next.sourceLang.code)
            .putString("target_lang", next.targetLang.code)
            .putString("translation_style", next.translationStyle.name)
            .putString("custom_style_note", next.customStyleNote)
            .putFloat("llm_temp", next.temperature)
            .putString("layout_style", next.layoutStyle.name)
            .putString("free_text_style", next.freeTextStyle.name)
            .putBoolean("translate_free_text", next.translateFreeText)
            .putBoolean("auto_clear_on_scroll", next.autoClearOnScroll)
            .putBoolean("auto_translate_on_scroll", next.autoTranslateOnScroll)
            .putBoolean("dim_idle_ball", next.dimIdleBall)
            .putBoolean("show_border_hint", next.showOriginalBorderHint)
            .putInt("idle_unload_min", next.idleUnloadMinutes)
            .putString("active_llm_id", next.activeLlmModelId)
            .putString("download_route", next.downloadRoute.name)
            .putInt("llm_threads", next.llmThreads)
            .putBoolean("onboarding_completed", next.onboardingCompleted)
            .putString("glossary_json", json.encodeToString(next.glossary))
            .apply()
    }

    fun switchComicMode(mode: ComicMode) {
        update { cur ->
            // Preserve AUTO mode if user relies on automatic language detection
            val nextSrc = if (cur.sourceLang == Lang.AUTO) Lang.AUTO else mode.defaultSourceLang
            cur.copy(comicMode = mode, sourceLang = nextSrc)
        }
    }

    fun setOnboardingCompleted(done: Boolean) {
        update { it.copy(onboardingCompleted = done) }
    }

    fun addGlossary(source: String, target: String) {
        val s = source.trim()
        val t = target.trim()
        if (s.isEmpty() || t.isEmpty()) return
        update { cur ->
            val filtered = cur.glossary.filterNot { it.source.equals(s, ignoreCase = true) }
            cur.copy(glossary = listOf(GlossaryEntry(s, t)) + filtered)
        }
    }

    fun removeGlossary(source: String) {
        update { cur ->
            cur.copy(glossary = cur.glossary.filterNot { it.source == source })
        }
    }
}
