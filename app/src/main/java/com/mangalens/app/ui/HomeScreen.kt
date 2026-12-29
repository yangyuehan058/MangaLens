package com.mangalens.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mangalens.app.core.AppSettings
import com.mangalens.app.core.ComicMode
import com.mangalens.app.core.Lang
import com.mangalens.app.core.ModelSpec
import com.mangalens.app.core.TranslationRunMode
import com.mangalens.app.core.TranslationStyle
import com.mangalens.app.ui.components.BrandMark
import com.mangalens.app.ui.components.LeadingIconBox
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
import com.mangalens.app.ui.theme.TileBlue
import com.mangalens.app.ui.theme.TileGreen
import com.mangalens.app.ui.theme.TileOrange
import com.mangalens.app.ui.theme.TileTeal
import com.mangalens.app.ui.theme.mochiPressGlow
import com.mangalens.app.ui.theme.pressScale
import com.mangalens.app.ui.theme.rememberReduceMotion

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    settings: AppSettings,
    scrollState: ScrollState = rememberScrollState(),
    activeModel: ModelSpec?,
    dualFastModel: ModelSpec? = null,
    dualRefinedModel: ModelSpec? = null,
    contextCount: Int = 0,
    glossaryCount: Int = 0,
    isNmtOnly: Boolean = false,
    isServiceRunning: Boolean,
    hasOverlayPermission: Boolean,
    onRequestOverlayPermission: () -> Unit,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onSwitchMode: (ComicMode) -> Unit,
    onSwitchRunMode: (TranslationRunMode) -> Unit = {},
    onToggleAutoSwitchRefined: (Boolean) -> Unit = {},
    onSwitchSeries: (String) -> Unit = {},
    onChangeStyle: (TranslationStyle) -> Unit,
    onChangeSourceLang: (Lang) -> Unit,
    onChangeTargetLang: (Lang) -> Unit,
    onGoModelHub: () -> Unit,
    onGoTestPage: () -> Unit,
    onGoSettings: () -> Unit = {}
) {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val haptics = LocalHapticFeedback.current
    val isDark = cs.background.red < 0.3f
    val okColor = if (isDark) StatusOkDark else StatusOkLight
    val okBg = if (isDark) StatusOkBgDark else StatusOkBgLight
    val warnColor = if (isDark) StatusWarnDark else StatusWarnLight
    val warnBg = if (isDark) StatusWarnBgDark else StatusWarnBgLight

    var showLangSheet by remember { mutableStateOf(false) }
    val reduceMotion = rememberReduceMotion()
    val livePulse = if (isServiceRunning && !reduceMotion) {
        val inf = rememberInfiniteTransition(label = "live_dot")
        inf.animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
            label = "dot_alpha"
        ).value
    } else 1f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Editorial header with subtle live dot badge
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandMark(size = 30.dp)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("漫译", style = ty.headlineMedium)
                }
            }
            Surface(
                shape = CircleShape,
                color = if (isServiceRunning) okBg else cs.surfaceContainer
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .graphicsLayer { alpha = livePulse }
                            .clip(CircleShape)
                            .background(if (isServiceRunning) okColor else cs.outline)
                    )
                    Text(
                        text = if (isServiceRunning) "悬浮球运行中" else "待命",
                        style = ty.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isServiceRunning) okColor else cs.onSurfaceVariant
                    )
                }
            }
        }

        // Primary Hero Card (thumb-friendly CTA + one-tap language pair pill)
        SectionCard(
            containerColor = cs.surfaceContainerLow,
            contentPadding = 16.dp
        ) {
            Surface(
                onClick = { showLangSheet = true },
                shape = MochiShapes.control,
                color = cs.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("翻译方向（点此切换）", style = ty.labelSmall, color = cs.onSurfaceVariant)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${settings.sourceLang.displayName}  →  ${settings.targetLang.displayName}",
                            style = ty.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    MochiIconTile(
                        icon = Icons.Outlined.SwapHoriz,
                        backgroundColor = TileBlue,
                        size = 34.dp
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            SegmentedPillRow(
                labels = TranslationRunMode.entries.map { it.shortName },
                selectedIndex = TranslationRunMode.entries.indexOf(settings.translationRunMode),
                onSelect = { idx ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSwitchRunMode(TranslationRunMode.entries[idx])
                },
                height = 38.dp
            )

            Spacer(Modifier.height(9.dp))

            if (settings.translationRunMode == TranslationRunMode.DUAL_PARALLEL) {
                val dualReady = dualFastModel != null && dualRefinedModel != null
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusBadge(
                        text = if (dualFastModel != null) "粗译 ✓" else "粗译 待下载",
                        containerColor = if (dualFastModel != null) okBg else warnBg,
                        contentColor = if (dualFastModel != null) okColor else warnColor
                    )
                    Text("→", style = ty.labelSmall, color = cs.onSurfaceVariant)
                    StatusBadge(
                        text = if (dualRefinedModel != null) "精译 ✓" else "精译 待下载",
                        containerColor = if (dualRefinedModel != null) okBg else warnBg,
                        contentColor = if (dualRefinedModel != null) okColor else warnColor
                    )
                    Spacer(Modifier.weight(1f))
                    if (!dualReady) {
                        Text(
                            "去模型页补齐",
                            style = ty.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.primary,
                            modifier = Modifier.clickable { onGoModelHub() }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (dualReady) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "精译完成自动切换（关则手动点「精 ✓」零等待切）",
                            style = ty.labelSmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        MochiSwitch(
                            checked = settings.autoSwitchToRefined,
                            onCheckedChange = onToggleAutoSwitchRefined
                        )
                    }
                } else {
                    Text(
                        "双轨并行需同时安装「极速粗译包 (ONNX)」与「精译大模型 (GGUF)」，才能先秒出粗译、后台同步精译。",
                        style = ty.labelSmall,
                        color = warnColor
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${settings.translationStyle.shortName} · ${activeModel?.displayName ?: "未安装模型"}",
                        style = ty.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Surface(
                onClick = onGoSettings,
                shape = CircleShape,
                color = cs.surfaceContainer
            ) {
                val isSingleDefault = settings.seriesProfiles.size == 1 &&
                    settings.activeSeriesProfile.id == AppSettings.DEFAULT_SERIES_ID
                val scopeLabel = if (isSingleDefault) "全局通用" else settings.activeSeriesProfile.name
                val memText = when {
                    !settings.enableContextMemory -> "记忆已关"
                    isNmtOnly -> "极速不用记忆"
                    else -> "记忆 $contextCount/8"
                }
                val termPart = if (glossaryCount > 0) " · 词条$glossaryCount" else ""
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "$scopeLabel$termPart · $memText",
                        style = ty.labelSmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Icon(
                        Icons.Outlined.ChevronRight,
                        contentDescription = "编辑译名与记忆",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                val primaryInteraction = remember { MutableInteractionSource() }
                val testInteraction = remember { MutableInteractionSource() }
                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (isServiceRunning) onStopCapture()
                        else if (!hasOverlayPermission) onRequestOverlayPermission()
                        else onStartCapture()
                    },
                    interactionSource = primaryInteraction,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .pressScale(primaryInteraction),
                    shape = RoundedCornerShape(13.dp),
                    colors = if (isServiceRunning) {
                        ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError)
                    } else {
                        ButtonDefaults.buttonColors()
                    }
                ) {
                    Icon(
                        imageVector = if (isServiceRunning) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            isServiceRunning -> "关闭悬浮球"
                            !hasOverlayPermission -> "授权悬浮窗"
                            else -> "启动悬浮球"
                        },
                        style = ty.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
                OutlinedButton(
                    onClick = onGoTestPage,
                    interactionSource = testInteraction,
                    modifier = Modifier
                        .height(48.dp)
                        .pressScale(testInteraction),
                    shape = RoundedCornerShape(13.dp),
                    border = BorderStroke(0.8.dp, cs.outlineVariant)
                ) {
                    Icon(Icons.Outlined.Science, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("实测")
                }
            }
        }

        // Reading Order & Quick Series Switcher
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("阅读序与作品", icon = Icons.AutoMirrored.Outlined.MenuBook)
            SectionCard(contentPadding = 12.dp) {
                SegmentedPillRow(
                    labels = ComicMode.entries.map { it.shortName },
                    selectedIndex = ComicMode.entries.indexOf(settings.comicMode),
                    onSelect = { onSwitchMode(ComicMode.entries[it]) },
                    height = 40.dp
                )
                if (settings.seriesProfiles.size > 1) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("作品：", style = ty.labelSmall, color = cs.onSurfaceVariant)
                        settings.seriesProfiles.forEach { profile ->
                            val isSel = profile.id == settings.activeSeriesId
                            Surface(
                                onClick = { onSwitchSeries(profile.id) },
                                shape = CircleShape,
                                color = if (isSel) cs.primaryContainer else cs.surfaceContainerHigh
                            ) {
                                Text(
                                    text = profile.name,
                                    style = ty.labelSmall.copy(
                                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (isSel) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Uniform 3x2 Translation Style Grid
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("翻译风格", icon = Icons.Outlined.AutoAwesome)
            SectionCard(contentPadding = 12.dp) {
                val styles = TranslationStyle.entries
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    styles.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowItems.forEach { st ->
                                val selected = settings.translationStyle == st
                                val tileInteraction = remember { MutableInteractionSource() }
                                Surface(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onChangeStyle(st)
                                    },
                                    interactionSource = tileInteraction,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 44.dp)
                                        .mochiPressGlow(tileInteraction, glowColor = cs.primary, maxAlpha = 0.12f)
                                        .pressScale(tileInteraction, pressedScale = 0.955f),
                                    shape = MochiShapes.chip,
                                    color = if (selected) cs.primaryContainer else cs.surfaceContainer,
                                    border = if (selected) BorderStroke(1.dp, cs.primary.copy(alpha = 0.6f)) else null
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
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
                Spacer(Modifier.height(9.dp))
                Text(
                    settings.translationStyle.description,
                    style = ty.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
                if (settings.translationRunMode == TranslationRunMode.SINGLE && activeModel?.engine == "onnx_nmt") {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "提示：当前为极速直译模型，不支持风格与前文控制；切到 Hy-MT3 或「双轨并行」后生效。",
                        style = ty.labelSmall,
                        color = warnColor,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                }
            }
        }

        // Grouped Environment Checklist (Mochi / iOS 26 icon tiles + hairline dividers)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("运行环境", icon = Icons.Outlined.VerifiedUser)
            SectionCard {
                MochiListRow(
                    title = "离线翻译模型",
                    subtitle = activeModel?.let { "${it.displayName} · ${it.quantization}" } ?: "未安装，点此选择并下载",
                    leading = {
                        MochiIconTile(
                            icon = Icons.Outlined.Memory,
                            backgroundColor = if (activeModel != null) TileBlue else TileOrange
                        )
                    },
                    trailing = {
                        StatusBadge(
                            text = if (activeModel != null) "就绪" else "去下载",
                            containerColor = if (activeModel != null) okBg else warnBg,
                            contentColor = if (activeModel != null) okColor else warnColor
                        )
                    },
                    chevron = true,
                    onClick = onGoModelHub
                )
                HorizontalDivider(Modifier.padding(start = 58.dp, end = 16.dp), 0.5.dp, cs.outlineVariant)
                MochiListRow(
                    title = "悬浮窗权限",
                    subtitle = if (hasOverlayPermission) "双击悬浮球即可原地叠加翻译" else "点此前往系统设置开启",
                    leading = {
                        MochiIconTile(
                            icon = Icons.Outlined.Layers,
                            backgroundColor = if (hasOverlayPermission) TileTeal else TileOrange
                        )
                    },
                    trailing = {
                        StatusBadge(
                            text = if (hasOverlayPermission) "已授权" else "待开启",
                            containerColor = if (hasOverlayPermission) okBg else warnBg,
                            contentColor = if (hasOverlayPermission) okColor else warnColor
                        )
                    },
                    chevron = !hasOverlayPermission,
                    onClick = if (!hasOverlayPermission) onRequestOverlayPermission else null
                )
                HorizontalDivider(Modifier.padding(start = 58.dp, end = 16.dp), 0.5.dp, cs.outlineVariant)
                MochiListRow(
                    title = "检测与多语 OCR 核心",
                    subtitle = "已内置 · 覆盖韩 / 日 / 英 / 中",
                    leading = {
                        MochiIconTile(
                            icon = Icons.Outlined.DocumentScanner,
                            backgroundColor = TileGreen
                        )
                    },
                    trailing = {
                        StatusBadge(text = "内置", containerColor = okBg, contentColor = okColor)
                    }
                )
            }
        }

        Spacer(Modifier.height(104.dp))
    }

    if (showLangSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showLangSheet = false },
            sheetState = sheetState,
            containerColor = cs.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("选择翻译语言", style = ty.titleLarge)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("源语言", style = ty.labelMedium, color = cs.primary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(Lang.AUTO, Lang.KO, Lang.JA, Lang.EN, Lang.FR, Lang.ES, Lang.ZH_HANS).forEach { lang ->
                            FilterChip(
                                selected = settings.sourceLang == lang,
                                onClick = { onChangeSourceLang(lang) },
                                label = { Text(lang.displayName, style = ty.labelMedium) }
                            )
                        }
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("目标语言", style = ty.labelMedium, color = cs.primary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(Lang.ZH_HANS, Lang.ZH_HANT, Lang.EN, Lang.JA, Lang.KO, Lang.FR, Lang.ES).forEach { lang ->
                            FilterChip(
                                selected = settings.targetLang == lang,
                                onClick = {
                                    onChangeTargetLang(lang)
                                    showLangSheet = false
                                },
                                label = { Text(lang.displayName, style = ty.labelMedium) }
                            )
                        }
                    }
                }
            }
        }
    }
}
