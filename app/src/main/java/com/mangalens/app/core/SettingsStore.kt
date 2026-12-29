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
    val translationStyle: TranslationStyle = TranslationStyle.NATURAL,
    val registerTags: List<String> = emptyList(),
    val customStyleNote: String = "",
    val enableContextMemory: Boolean = true,
    val useStyleAnchor: Boolean = false,
    val temperature: Float = 0.22f,
    val layoutStyle: LayoutStyle = LayoutStyle.AUTO,
    val freeTextStyle: FreeTextStyle = FreeTextStyle.FROSTED_PILL,
    val translateFreeText: Boolean = true,
    val mergeSplitBubbles: Boolean = true,
    val enablePolishPass: Boolean = false,
    val autoClearOnScroll: Boolean = true,
    val autoTranslateOnScroll: Boolean = false,
    val dimIdleBall: Boolean = true,
    val glassMaterialEnabled: Boolean = true,
    val pureBlackDark: Boolean = true,
    val showOriginalBorderHint: Boolean = false,
    val idleUnloadMinutes: Int = 10,
    val activeLlmModelId: String = "tx-hymt3-1.8b-q4km",
    val translationRunMode: TranslationRunMode = TranslationRunMode.SINGLE,
    val dualFastModelId: String = "nmt-opus-fast-int8",
    val dualRefinedModelId: String = "tx-hymt3-1.8b-q4km",
    val autoSwitchToRefined: Boolean = false,
    val downloadRoute: DownloadRoute = DownloadRoute.AUTO,
    val llmThreads: Int = 4,
    val onboardingCompleted: Boolean = false,
    val glossary: List<GlossaryEntry> = emptyList(),
    val activeSeriesId: String = DEFAULT_SERIES_ID,
    val seriesProfiles: List<SeriesProfile> = listOf(SeriesProfile(DEFAULT_SERIES_ID, "默认预设"))
) {
    val activeSeriesProfile: SeriesProfile
        get() = seriesProfiles.firstOrNull { it.id == activeSeriesId }
            ?: seriesProfiles.firstOrNull()
            ?: SeriesProfile(DEFAULT_SERIES_ID, "默认预设")

    companion object {
        const val DEFAULT_SERIES_ID = "default"
    }
}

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
        val style = TranslationStyle.fromLegacyName(
            prefs.getString("translation_style", TranslationStyle.NATURAL.name)
        )
        val layout = prefs.getString("layout_style", LayoutStyle.AUTO.name)
            ?.let { runCatching { LayoutStyle.valueOf(it) }.getOrNull() }
            ?: LayoutStyle.AUTO
        val freeTextStyle = prefs.getString("free_text_style", FreeTextStyle.FROSTED_PILL.name)
            ?.let { runCatching { FreeTextStyle.valueOf(it) }.getOrNull() }
            ?: FreeTextStyle.FROSTED_PILL
        val glossaryRaw = prefs.getString("glossary_json", "[]") ?: "[]"
        val legacyGlossary = runCatching { json.decodeFromString<List<GlossaryEntry>>(glossaryRaw) }
            .getOrDefault(emptyList())
        val legacyNote = prefs.getString("custom_style_note", "") ?: ""

        val profilesRaw = prefs.getString("series_profiles_json", null)
        val migratedProfilesRaw = profilesRaw?.replace("\"MANHWA_DRAMA\"", "\"INTENSE_DRAMA\"")
        val loadedProfiles = if (!migratedProfilesRaw.isNullOrBlank()) {
            runCatching { json.decodeFromString<List<SeriesProfile>>(migratedProfilesRaw) }
                .getOrDefault(emptyList())
        } else emptyList()

        val profiles = if (loadedProfiles.isNotEmpty()) {
            loadedProfiles
        } else {
            // Auto-migrate existing global settings into the default series profile
            listOf(
                SeriesProfile(
                    id = AppSettings.DEFAULT_SERIES_ID,
                    name = "默认预设",
                    comicMode = mode,
                    translationStyle = style,
                    roleToneNote = legacyNote,
                    glossary = legacyGlossary
                )
            )
        }

        val activeSeriesId = prefs.getString("active_series_id", AppSettings.DEFAULT_SERIES_ID)
            ?.takeIf { id -> profiles.any { it.id == id } }
            ?: profiles.first().id
        val activeProfile = profiles.first { it.id == activeSeriesId }

        val downloadRoute = prefs.getString("download_route", DownloadRoute.AUTO.name)
            ?.let { runCatching { DownloadRoute.valueOf(it) }.getOrNull() }
            ?: DownloadRoute.AUTO

        val runMode = prefs.getString("translation_run_mode", TranslationRunMode.SINGLE.name)
            ?.let { runCatching { TranslationRunMode.valueOf(it) }.getOrNull() }
            ?: TranslationRunMode.SINGLE

        val cores = Runtime.getRuntime().availableProcessors()
        val defaultThreads = if (cores >= 6) 4 else 2

        return AppSettings(
            themeMode = themeMode,
            comicMode = activeProfile.comicMode,
            sourceLang = src,
            targetLang = tgt,
            translationStyle = activeProfile.translationStyle,
            registerTags = activeProfile.registerTags,
            customStyleNote = activeProfile.roleToneNote,
            enableContextMemory = activeProfile.enableContextMemory,
            useStyleAnchor = activeProfile.useStyleAnchor,
            temperature = prefs.getFloat("llm_temp", 0.22f).coerceIn(0f, 0.7f),
            layoutStyle = layout,
            freeTextStyle = freeTextStyle,
            translateFreeText = prefs.getBoolean("translate_free_text", true),
            mergeSplitBubbles = prefs.getBoolean("merge_split_bubbles", true),
            enablePolishPass = prefs.getBoolean("enable_polish_pass", false),
            autoClearOnScroll = prefs.getBoolean("auto_clear_on_scroll", true),
            autoTranslateOnScroll = prefs.getBoolean("auto_translate_on_scroll", false),
            dimIdleBall = prefs.getBoolean("dim_idle_ball", true),
            glassMaterialEnabled = prefs.getBoolean("glass_material_enabled", true),
            pureBlackDark = prefs.getBoolean("pure_black_dark", true),
            showOriginalBorderHint = prefs.getBoolean("show_border_hint", false),
            idleUnloadMinutes = prefs.getInt("idle_unload_min", 10),
            activeLlmModelId = prefs.getString("active_llm_id", "tx-hymt3-1.8b-q4km") ?: "tx-hymt3-1.8b-q4km",
            translationRunMode = runMode,
            dualFastModelId = prefs.getString("dual_fast_model_id", "nmt-opus-fast-int8") ?: "nmt-opus-fast-int8",
            dualRefinedModelId = prefs.getString("dual_refined_model_id", "tx-hymt3-1.8b-q4km") ?: "tx-hymt3-1.8b-q4km",
            autoSwitchToRefined = prefs.getBoolean("auto_switch_to_refined", false),
            downloadRoute = downloadRoute,
            llmThreads = prefs.getInt("llm_threads", defaultThreads),
            onboardingCompleted = prefs.getBoolean("onboarding_completed", false),
            glossary = activeProfile.glossary,
            activeSeriesId = activeSeriesId,
            seriesProfiles = profiles
        )
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val rawNext = transform(_state.value)
        // Keep active SeriesProfile mirrored with per-book settings
        val syncedProfiles = rawNext.seriesProfiles.map { p ->
            if (p.id == rawNext.activeSeriesId) {
                p.copy(
                    comicMode = rawNext.comicMode,
                    translationStyle = rawNext.translationStyle,
                    registerTags = rawNext.registerTags,
                    roleToneNote = rawNext.customStyleNote,
                    enableContextMemory = rawNext.enableContextMemory,
                    useStyleAnchor = rawNext.useStyleAnchor,
                    glossary = rawNext.glossary
                )
            } else p
        }
        val next = rawNext.copy(seriesProfiles = syncedProfiles)
        persist(next)
    }

    private fun persist(next: AppSettings) {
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
            .putBoolean("merge_split_bubbles", next.mergeSplitBubbles)
            .putBoolean("enable_polish_pass", next.enablePolishPass)
            .putBoolean("auto_clear_on_scroll", next.autoClearOnScroll)
            .putBoolean("auto_translate_on_scroll", next.autoTranslateOnScroll)
            .putBoolean("dim_idle_ball", next.dimIdleBall)
            .putBoolean("glass_material_enabled", next.glassMaterialEnabled)
            .putBoolean("pure_black_dark", next.pureBlackDark)
            .putBoolean("show_border_hint", next.showOriginalBorderHint)
            .putInt("idle_unload_min", next.idleUnloadMinutes)
            .putString("active_llm_id", next.activeLlmModelId)
            .putString("translation_run_mode", next.translationRunMode.name)
            .putString("dual_fast_model_id", next.dualFastModelId)
            .putString("dual_refined_model_id", next.dualRefinedModelId)
            .putBoolean("auto_switch_to_refined", next.autoSwitchToRefined)
            .putString("download_route", next.downloadRoute.name)
            .putInt("llm_threads", next.llmThreads)
            .putBoolean("onboarding_completed", next.onboardingCompleted)
            .putString("glossary_json", json.encodeToString(next.glossary))
            .putString("active_series_id", next.activeSeriesId)
            .putString("series_profiles_json", json.encodeToString(next.seriesProfiles))
            .apply()
    }

    fun switchSeriesProfile(profileId: String) {
        val cur = _state.value
        val target = cur.seriesProfiles.firstOrNull { it.id == profileId } ?: return
        val nextSrc = if (cur.sourceLang == Lang.AUTO) Lang.AUTO else target.comicMode.defaultSourceLang
        persist(
            cur.copy(
                activeSeriesId = target.id,
                comicMode = target.comicMode,
                translationStyle = target.translationStyle,
                registerTags = target.registerTags,
                customStyleNote = target.roleToneNote,
                enableContextMemory = target.enableContextMemory,
                useStyleAnchor = target.useStyleAnchor,
                glossary = target.glossary,
                sourceLang = nextSrc
            )
        )
    }

    fun createSeriesProfile(name: String): SeriesProfile? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val cur = _state.value
        val profile = SeriesProfile(
            id = "series-${System.currentTimeMillis()}",
            name = trimmed.take(24),
            comicMode = cur.comicMode,
            translationStyle = cur.translationStyle,
            registerTags = emptyList(),
            roleToneNote = "",
            enableContextMemory = true,
            useStyleAnchor = false,
            glossary = emptyList()
        )
        persist(
            cur.copy(
                activeSeriesId = profile.id,
                seriesProfiles = cur.seriesProfiles + profile,
                registerTags = emptyList(),
                customStyleNote = "",
                enableContextMemory = true,
                useStyleAnchor = false,
                glossary = emptyList()
            )
        )
        return profile
    }

    fun deleteActiveSeriesProfile() {
        val cur = _state.value
        if (cur.seriesProfiles.size <= 1) return
        val remaining = cur.seriesProfiles.filterNot { it.id == cur.activeSeriesId }
        val fallback = remaining.first()
        persist(
            cur.copy(
                seriesProfiles = remaining,
                activeSeriesId = fallback.id,
                comicMode = fallback.comicMode,
                translationStyle = fallback.translationStyle,
                registerTags = fallback.registerTags,
                customStyleNote = fallback.roleToneNote,
                enableContextMemory = fallback.enableContextMemory,
                useStyleAnchor = fallback.useStyleAnchor,
                glossary = fallback.glossary
            )
        )
    }

    fun switchComicMode(mode: ComicMode) {
        update { cur ->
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
