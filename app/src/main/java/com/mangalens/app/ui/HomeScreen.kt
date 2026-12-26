package com.mangalens.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mangalens.app.core.AppSettings
import com.mangalens.app.core.ComicMode
import com.mangalens.app.core.Lang
import com.mangalens.app.core.ModelSpec
import com.mangalens.app.core.TranslationStyle
import com.mangalens.app.ui.components.BrandMark
import com.mangalens.app.ui.theme.SectionCard
import com.mangalens.app.ui.theme.StatusOkDark
import com.mangalens.app.ui.theme.StatusOkLight

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    settings: AppSettings,
    activeModel: ModelSpec?,
    isServiceRunning: Boolean,
    hasOverlayPermission: Boolean,
    onRequestOverlayPermission: () -> Unit,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onSwitchMode: (ComicMode) -> Unit,
    onChangeStyle: (TranslationStyle) -> Unit,
    onChangeSourceLang: (Lang) -> Unit,
    onChangeTargetLang: (Lang) -> Unit,
    onGoModelHub: () -> Unit,
    onGoTestPage: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val isDark = cs.background.red < 0.3f
    val okColor = if (isDark) StatusOkDark else StatusOkLight

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Editorial header (Mihon / ReadYou style) with compact brand mark
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandMark(size = 30.dp)
                Spacer(Modifier.width(10.dp))
                Text("漫译", style = ty.headlineLarge)
            }
            Text(
                text = if (isServiceRunning) "悬浮球已开启" else "待命",
                style = ty.labelMedium,
                color = if (isServiceRunning) okColor else cs.onSurfaceVariant
            )
        }

        // Primary action block
        SectionCard(
            containerColor = cs.surfaceContainerLow,
            contentPadding = 18.dp
        ) {
            Text(
                text = "${settings.sourceLang.displayName}  →  ${settings.targetLang.displayName}",
                style = ty.titleLarge
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${settings.activeSeriesProfile.name} · ${settings.comicMode.shortName} · ${settings.translationStyle.displayName} · ${activeModel?.displayName ?: "未安装模型"}",
                style = ty.bodySmall,
                color = cs.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        if (isServiceRunning) onStopCapture()
                        else if (!hasOverlayPermission) onRequestOverlayPermission()
                        else onStartCapture()
                    },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = if (isServiceRunning) {
                        ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError)
                    } else {
                        ButtonDefaults.buttonColors()
                    }
                ) {
                    Icon(
                        imageVector = if (isServiceRunning) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            isServiceRunning -> "关闭悬浮球"
                            !hasOverlayPermission -> "授权悬浮窗"
                            else -> "启动悬浮球"
                        },
                        style = ty.labelLarge
                    )
                }
                OutlinedButton(
                    onClick = onGoTestPage,
                    modifier = Modifier.height(46.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("样张实测")
                }
            }
        }

        // Genre / Tone style selector (key feature for lively manhwa localization!)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("翻译风格", style = ty.labelMedium, color = cs.primary, modifier = Modifier.padding(start = 4.dp))
            SectionCard(contentPadding = 14.dp) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TranslationStyle.entries.forEach { st ->
                        FilterChip(
                            selected = settings.translationStyle == st,
                            onClick = { onChangeStyle(st) },
                            label = { Text(st.displayName, style = ty.labelMedium) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    settings.translationStyle.description,
                    style = ty.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
        }

        // Language & Comic mode
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("版式与语言", style = ty.labelMedium, color = cs.primary, modifier = Modifier.padding(start = 4.dp))
            SectionCard(contentPadding = 14.dp) {
                Text("漫画阅读序", style = ty.labelMedium, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ComicMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.comicMode == mode,
                            onClick = { onSwitchMode(mode) },
                            label = { Text(mode.shortName, style = ty.labelMedium) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("源语言", style = ty.labelMedium, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Lang.AUTO, Lang.KO, Lang.JA, Lang.EN, Lang.FR, Lang.ES, Lang.ZH_HANS).forEach { lang ->
                        FilterChip(
                            selected = settings.sourceLang == lang,
                            onClick = { onChangeSourceLang(lang) },
                            label = { Text(lang.displayName, style = ty.labelMedium) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("目标语言", style = ty.labelMedium, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Lang.ZH_HANS, Lang.ZH_HANT, Lang.EN, Lang.JA, Lang.KO, Lang.FR, Lang.ES).forEach { lang ->
                        FilterChip(
                            selected = settings.targetLang == lang,
                            onClick = { onChangeTargetLang(lang) },
                            label = { Text(lang.displayName, style = ty.labelMedium) }
                        )
                    }
                }
            }
        }

        // System status list (clean settings-style rows)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("环境与模型", style = ty.labelMedium, color = cs.primary, modifier = Modifier.padding(start = 4.dp))
            SectionCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onGoModelHub() }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("离线翻译模型", style = ty.titleSmall)
                        Text(
                            activeModel?.let { "${it.displayName} · ${it.quantization}" } ?: "未安装，点此下载或导入",
                            style = ty.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant)
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), 0.5.dp, cs.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !hasOverlayPermission) { onRequestOverlayPermission() }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("悬浮窗权限", style = ty.titleSmall)
                        Text(
                            if (hasOverlayPermission) "已授权，双击悬浮球即可原地叠加翻译" else "点此前往系统设置开启",
                            style = ty.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = if (hasOverlayPermission) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = if (hasOverlayPermission) okColor else cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), 0.5.dp, cs.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("检测与多语 OCR 核心", style = ty.titleSmall)
                        Text(
                            "已内置 · 支持韩 / 日 / 英 / 中",
                            style = ty.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                    Text("就绪", style = ty.labelMedium.copy(fontWeight = FontWeight.Medium), color = okColor)
                }
            }
        }

        // Reserve breathing room above the floating capsule navigation bar
        Spacer(Modifier.height(92.dp))
    }
}
