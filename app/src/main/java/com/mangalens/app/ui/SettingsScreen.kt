package com.mangalens.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FormatColorText
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mangalens.app.core.AppSettings
import com.mangalens.app.core.ContextPair
import com.mangalens.app.core.FreeTextStyle
import com.mangalens.app.core.LayoutStyle
import com.mangalens.app.core.RegisterTag
import com.mangalens.app.core.ThemeMode
import com.mangalens.app.core.TranslationStyle
import com.mangalens.app.ui.components.MochiIconTile
import com.mangalens.app.ui.components.MochiListRow
import com.mangalens.app.ui.components.MochiSwitch
import com.mangalens.app.ui.components.SectionHeader
import com.mangalens.app.ui.components.SegmentedPillRow
import com.mangalens.app.ui.components.StatusBadge
import com.mangalens.app.ui.theme.MochiShapes
import com.mangalens.app.ui.theme.SectionCard
import com.mangalens.app.ui.theme.StatusOkBgDark
import com.mangalens.app.ui.theme.StatusOkBgLight
import com.mangalens.app.ui.theme.StatusOkDark
import com.mangalens.app.ui.theme.StatusOkLight
import com.mangalens.app.ui.theme.StatusWarnBgDark
import com.mangalens.app.ui.theme.StatusWarnBgLight
import com.mangalens.app.ui.theme.StatusWarnDark
import com.mangalens.app.ui.theme.StatusWarnLight
import com.mangalens.app.ui.theme.TileGreen

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    scrollState: ScrollState = rememberScrollState(),
    contextPairs: List<ContextPair> = emptyList(),
    isNmtOnly: Boolean = false,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onSwitchSeries: (String) -> Unit,
    onCreateSeries: (String) -> Unit,
    onDeleteActiveSeries: () -> Unit,
    onAddGlossary: (String, String) -> Unit,
    onRemoveGlossary: (String) -> Unit,
    onRemoveContextPair: (Int) -> Unit = {},
    onClearContext: () -> Unit,
    onReplayOnboarding: () -> Unit
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val isDark = cs.background.red < 0.3f
    val okColor = if (isDark) StatusOkDark else StatusOkLight
    val okBg = if (isDark) StatusOkBgDark else StatusOkBgLight
    val warnColor = if (isDark) StatusWarnDark else StatusWarnLight
    val warnBg = if (isDark) StatusWarnBgDark else StatusWarnBgLight

    var srcInput by remember { mutableStateOf("") }
    var tgtInput by remember { mutableStateOf("") }
    var seriesInput by remember { mutableStateOf("") }
    val activeProfile = settings.activeSeriesProfile
    val tempStops = listOf(0.0f, 0.22f, 0.42f)
    val tempIndex = tempStops.indices.minByOrNull { kotlin.math.abs(settings.temperature - tempStops[it]) } ?: 1

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text("偏好", style = ty.headlineMedium, modifier = Modifier.padding(top = 6.dp))

        // Appearance & Advanced Materials (Mochi Liquid Glass + OLED pure black)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("外观与材质", icon = Icons.Outlined.Palette)
            SectionCard(contentPadding = 14.dp) {
                SegmentedPillRow(
                    labels = ThemeMode.entries.map { it.displayName },
                    selectedIndex = ThemeMode.entries.indexOf(settings.themeMode),
                    onSelect = { idx -> onUpdate { it.copy(themeMode = ThemeMode.entries[idx]) } }
                )
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                SettingSwitchRow(
                    title = "液态玻璃材质",
                    subtitle = "Android 12+ 开启实时模糊与 AGSL 光影折射边缘（旧机自动降级）",
                    checked = settings.glassMaterialEnabled,
                    onCheckedChange = { v -> onUpdate { it.copy(glassMaterialEnabled = v) } }
                )
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                SettingSwitchRow(
                    title = "深色纯黑画布（OLED）",
                    subtitle = "深色模式下使用纯黑背景搭配浮起卡片，省电通透",
                    checked = settings.pureBlackDark,
                    onCheckedChange = { v -> onUpdate { it.copy(pureBlackDark = v) } }
                )
            }
        }

        // Unified Book Card: one place for switching series, tone tags, glossary, and rolling context memory
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("当前作品（一书一档）· ${activeProfile.name}", icon = Icons.AutoMirrored.Outlined.MenuBook)
            SectionCard(contentPadding = 14.dp) {
                // Step 1: Switch / Create book profile
                BookStepLabel("① 切换或新建作品")
                Spacer(Modifier.height(4.dp))
                Text(
                    "每部漫画单独保存以下 3 项设置（文风与说话习惯、固定译名、连读记忆），切书不串味。",
                    style = ty.bodySmall,
                    color = cs.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    settings.seriesProfiles.forEach { profile ->
                        FilterChip(
                            selected = profile.id == settings.activeSeriesId,
                            onClick = { onSwitchSeries(profile.id) },
                            label = { Text(profile.name, style = ty.labelMedium) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = seriesInput,
                        onValueChange = { seriesInput = it },
                        label = { Text("新建作品") },
                        placeholder = { Text("如：某韩漫 / 某日漫", style = ty.bodySmall) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (seriesInput.isNotBlank()) {
                                onCreateSeries(seriesInput)
                                seriesInput = ""
                            }
                        },
                        shape = RoundedCornerShape(11.dp),
                        modifier = Modifier.height(50.dp)
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = "新建作品")
                    }
                    if (settings.seriesProfiles.size > 1) {
                        IconButton(onClick = onDeleteActiveSeries) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除当前作品预设", tint = cs.onSurfaceVariant)
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                Spacer(Modifier.height(14.dp))

                // Step 2: Style & 1-tap register tags (universal across languages, zero typing required)
                BookStepLabel("② 翻译风格与说话习惯（全语种通用）")
                Spacer(Modifier.height(4.dp))
                Text(
                    "风格只调整措辞与节奏，不会改写原意；韩 / 日 / 英等语种的人称与礼貌细化会由底层按识别语种自动完成。",
                    style = ty.bodySmall,
                    color = cs.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                val styles = TranslationStyle.entries
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    styles.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowItems.forEach { st ->
                                val selected = settings.translationStyle == st
                                Surface(
                                    onClick = { onUpdate { it.copy(translationStyle = st) } },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 38.dp),
                                    shape = MochiShapes.chip,
                                    color = if (selected) cs.primaryContainer else cs.surfaceContainer,
                                    border = if (selected) BorderStroke(1.dp, cs.primary.copy(alpha = 0.55f)) else null
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = st.shortName,
                                            style = ty.labelMedium.copy(
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "细调口吻标签（不用打字，可多选）",
                    style = ty.labelSmall,
                    color = cs.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    RegisterTag.entries.forEach { tag ->
                        val isSelected = tag.name in settings.registerTags
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                onUpdate { cur ->
                                    val next = if (isSelected) {
                                        cur.registerTags - tag.name
                                    } else {
                                        cur.registerTags + tag.name
                                    }
                                    cur.copy(registerTags = next)
                                }
                            },
                            label = { Text(tag.label, style = ty.labelMedium) }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                SettingSwitchRow(
                    title = "附带风格参考例句",
                    subtitle = "默认关闭，避免预设例句把无关作品带偏成同一口吻",
                    checked = settings.useStyleAnchor,
                    onCheckedChange = { v -> onUpdate { it.copy(useStyleAnchor = v) } }
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = settings.customStyleNote,
                    onValueChange = { v -> onUpdate { it.copy(customStyleNote = v) } },
                    label = { Text("补充说明（选填）") },
                    placeholder = { Text("例：主角对上司礼貌克制，私下对好友随性直白", style = ty.bodySmall) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = false,
                    maxLines = 3
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "提示：手机端 1.8B 小模型仅能据此微调称谓、语气与节奏，无法替代 4B–7B 或云端多模态模型的剧情理解。",
                    style = ty.labelSmall,
                    color = cs.onSurfaceVariant
                )

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                Spacer(Modifier.height(14.dp))

                // Step 3: Persistent Glossary (long-term rules)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BookStepLabel("③ 固定译名表（长期生效）")
                    if (settings.glossary.isNotEmpty()) {
                        StatusBadge("${settings.glossary.size} 条", cs.primaryContainer, cs.onPrimaryContainer)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "锁定人名或专有名词，每页都会优先按这里翻；长按译文气泡也能快速添加。",
                    style = ty.bodySmall,
                    color = cs.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = srcInput,
                        onValueChange = { srcInput = it },
                        label = { Text("原文") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = tgtInput,
                        onValueChange = { tgtInput = it },
                        label = { Text("译名") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            onAddGlossary(srcInput, tgtInput)
                            srcInput = ""
                            tgtInput = ""
                        },
                        shape = RoundedCornerShape(11.dp),
                        modifier = Modifier.height(50.dp)
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = "添加")
                    }
                }
                if (settings.glossary.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    settings.glossary.forEachIndexed { idx, entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${entry.source}  →  ${entry.target}", modifier = Modifier.weight(1f), style = ty.bodyMedium)
                            IconButton(onClick = { onRemoveGlossary(entry.source) }) {
                                Icon(Icons.Outlined.Close, contentDescription = "删除词条", tint = cs.onSurfaceVariant)
                            }
                        }
                        if (idx < settings.glossary.lastIndex) {
                            HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                Spacer(Modifier.height(14.dp))

                // Step 4: Rolling Cross-Page Context Memory (transparent, toggleable, per-line deletable)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BookStepLabel("④ 跨页连读记忆")
                            val (badgeText, badgeBg, badgeFg) = when {
                                !settings.enableContextMemory -> Triple("已关闭", cs.surfaceContainerHigh, cs.onSurfaceVariant)
                                isNmtOnly -> Triple("极速包不用", warnBg, warnColor)
                                else -> Triple("生效中 ${contextPairs.size}/8", okBg, okColor)
                            }
                            StatusBadge(text = badgeText, containerColor = badgeBg, contentColor = badgeFg)
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "仅 GGUF / 双轨精译时生效：帮模型认清跨页的「他/她/那个」及称呼一致，不会改变整本书画风；已自动过滤低置信 OCR 乱码。",
                            style = ty.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    MochiSwitch(
                        checked = settings.enableContextMemory,
                        onCheckedChange = { v -> onUpdate { it.copy(enableContextMemory = v) } }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(cs.surfaceContainerLow)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    if (contextPairs.isEmpty()) {
                        Text(
                            if (settings.enableContextMemory) {
                                "暂无记录。用精译模型翻过漫画后，最近 8 句会自动出现在这里；如果哪句翻错了，可直接点右侧 × 删掉它，避免带偏下一页。"
                            } else {
                                "连读记忆已关闭。每页将独立翻译，不读取也不写入历史对白。"
                            },
                            style = ty.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            contextPairs.forEachIndexed { idx, pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${idx + 1}.",
                                        style = ty.labelSmall,
                                        color = cs.onSurfaceVariant,
                                        modifier = Modifier.width(18.dp)
                                    )
                                    Text(
                                        text = "${pair.source}  →  ${pair.target}",
                                        style = ty.bodySmall,
                                        color = cs.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { onRemoveContextPair(idx) },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.Close,
                                            contentDescription = "删除此条记忆",
                                            tint = cs.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                if (idx < contextPairs.lastIndex) {
                                    HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant.copy(alpha = 0.6f))
                                }
                            }
                        }
                    }
                }
                if (contextPairs.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onClearContext,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(11.dp)
                    ) {
                        Text("清空「${activeProfile.name}」的全部连读记忆 (${contextPairs.size})")
                    }
                }
            }
        }

        // Global translation engine fluency knobs
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("翻译流畅度（全局引擎）", icon = Icons.Outlined.AutoAwesome)
            SectionCard(contentPadding = 14.dp) {
                SettingSwitchRow(
                    title = "跨气泡合句翻译",
                    subtitle = "相邻半句合并译完再切回，语序更连贯",
                    checked = settings.mergeSplitBubbles,
                    onCheckedChange = { v -> onUpdate { it.copy(mergeSplitBubbles = v) } }
                )
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                SettingSwitchRow(
                    title = "双步口语润色（精译模式）",
                    subtitle = "译后再去一遍翻译腔（约 +1 秒；长按气泡也可单句润色）",
                    checked = settings.enablePolishPass,
                    onCheckedChange = { v -> onUpdate { it.copy(enablePolishPass = v) } }
                )
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                Spacer(Modifier.height(10.dp))
                Text("采样温度（越高越灵动，过低偏平淡）", style = ty.bodySmall, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                SegmentedPillRow(
                    labels = listOf("稳重 0.0", "自然 0.22", "生动 0.42"),
                    selectedIndex = tempIndex,
                    onSelect = { idx -> onUpdate { it.copy(temperature = tempStops[idx]) } }
                )
            }
        }

        // Rendering & Overlay
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("排版与交互", icon = Icons.Outlined.FormatColorText)
            SectionCard(contentPadding = 14.dp) {
                Text("译文方向", style = ty.bodySmall, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                SegmentedPillRow(
                    labels = LayoutStyle.entries.map { it.displayName },
                    selectedIndex = LayoutStyle.entries.indexOf(settings.layoutStyle),
                    onSelect = { idx -> onUpdate { it.copy(layoutStyle = LayoutStyle.entries[idx]) } }
                )
                Spacer(Modifier.height(10.dp))
                Text("彩底 / 框外文字样式", style = ty.bodySmall, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                SegmentedPillRow(
                    labels = FreeTextStyle.entries.map { it.displayName },
                    selectedIndex = FreeTextStyle.entries.indexOf(settings.freeTextStyle),
                    onSelect = { idx -> onUpdate { it.copy(freeTextStyle = FreeTextStyle.entries[idx]) } }
                )
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                SettingSwitchRow(
                    title = "翻译气泡外自由文字",
                    subtitle = "关闭后只翻译对白气泡",
                    checked = settings.translateFreeText,
                    onCheckedChange = { v -> onUpdate { it.copy(translateFreeText = v) } }
                )
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                SettingSwitchRow(
                    title = "停稳自动连译（条漫省手）",
                    subtitle = "滑动停稳约 0.8–1.5 秒自动翻译新画面",
                    checked = settings.autoTranslateOnScroll,
                    onCheckedChange = { v -> onUpdate { it.copy(autoTranslateOnScroll = v) } }
                )
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                SettingSwitchRow(
                    title = "悬浮球闲置半透明",
                    subtitle = "3.5 秒未操作自动淡出至 42%",
                    checked = settings.dimIdleBall,
                    onCheckedChange = { v -> onUpdate { it.copy(dimIdleBall = v) } }
                )
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                SettingSwitchRow(
                    title = "翻页后自动清除旧译文",
                    subtitle = "零拷贝亮度检测 + 3.2 秒阅读保护期",
                    checked = settings.autoClearOnScroll,
                    onCheckedChange = { v -> onUpdate { it.copy(autoClearOnScroll = v) } }
                )
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                SettingSwitchRow(
                    title = "显示气泡边框调试线",
                    subtitle = "用于检查遮罩贴合度",
                    checked = settings.showOriginalBorderHint,
                    onCheckedChange = { v -> onUpdate { it.copy(showOriginalBorderHint = v) } }
                )
            }
        }

        // Performance & ROM background keep-alive
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("性能与保活", icon = Icons.Outlined.Speed)
            SectionCard(contentPadding = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("推理线程数", style = ty.bodyMedium)
                    StatusBadge("${settings.llmThreads} 核", cs.primaryContainer, cs.onPrimaryContainer)
                }
                Slider(
                    value = settings.llmThreads.toFloat(),
                    onValueChange = { v -> onUpdate { it.copy(llmThreads = v.toInt()) } },
                    valueRange = 2f..8f,
                    steps = 5
                )
                Text(
                    "天玑 9300 / 骁龙 8 系全大核建议 4–6 核（预填充自动启用多核）",
                    style = ty.labelSmall,
                    color = cs.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("闲置释放模型", style = ty.bodyMedium)
                    StatusBadge("${settings.idleUnloadMinutes} 分钟", cs.primaryContainer, cs.onPrimaryContainer)
                }
                Slider(
                    value = settings.idleUnloadMinutes.toFloat(),
                    onValueChange = { v -> onUpdate { it.copy(idleUnloadMinutes = v.toInt()) } },
                    valueRange = 1f..30f,
                    steps = 28
                )
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                MochiListRow(
                    title = "防杀后台 / 电池白名单",
                    subtitle = "小米 / OPPO / vivo 建议开启「无限制」与自启动",
                    leading = {
                        MochiIconTile(
                            icon = Icons.Outlined.BatterySaver,
                            backgroundColor = TileGreen,
                            size = 32.dp
                        )
                    },
                    chevron = true,
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                            )
                        }
                    }
                )
            }
        }

        OutlinedButton(
            onClick = onReplayOnboarding,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text("重新查看新手引导")
        }

        Spacer(Modifier.height(104.dp))
    }
}

@Composable
private fun BookStepLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        MochiSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
