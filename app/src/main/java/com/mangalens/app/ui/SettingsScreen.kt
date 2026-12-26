package com.mangalens.app.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mangalens.app.core.AppSettings
import com.mangalens.app.core.FreeTextStyle
import com.mangalens.app.core.LayoutStyle
import com.mangalens.app.core.ThemeMode
import com.mangalens.app.ui.theme.SectionCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onSwitchSeries: (String) -> Unit,
    onCreateSeries: (String) -> Unit,
    onDeleteActiveSeries: () -> Unit,
    onAddGlossary: (String, String) -> Unit,
    onRemoveGlossary: (String) -> Unit,
    onClearContext: () -> Unit,
    onReplayOnboarding: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    var srcInput by remember { mutableStateOf("") }
    var tgtInput by remember { mutableStateOf("") }
    var seriesInput by remember { mutableStateOf("") }
    val activeProfile = settings.activeSeriesProfile

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text("偏好", style = ty.headlineLarge, modifier = Modifier.padding(top = 6.dp))

        // Appearance
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("外观", style = ty.labelMedium, color = cs.primary, modifier = Modifier.padding(start = 4.dp))
            SectionCard(contentPadding = 14.dp) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { tm ->
                        FilterChip(
                            selected = settings.themeMode == tm,
                            onClick = { onUpdate { it.copy(themeMode = tm) } },
                            label = { Text(tm.displayName, style = ty.labelMedium) }
                        )
                    }
                }
            }
        }

        // Per-series character & context profiles
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("作品预设（独立术语与语境）", style = ty.labelMedium, color = cs.primary, modifier = Modifier.padding(start = 4.dp))
            SectionCard(contentPadding = 14.dp) {
                Text(
                    "每部漫画单独保存阅读序、文风、角色口吻、术语表与最近 8 句跨页记忆，切书不串台。",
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
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = seriesInput,
                        onValueChange = { seriesInput = it },
                        label = { Text("新建作品预设") },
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
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = "新建作品")
                    }
                    if (settings.seriesProfiles.size > 1) {
                        IconButton(onClick = onDeleteActiveSeries) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除当前作品预设", tint = cs.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // Translation fluency, expressiveness & role card
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("翻译流畅度与角色口吻 · ${activeProfile.name}", style = ty.labelMedium, color = cs.primary, modifier = Modifier.padding(start = 4.dp))
            SectionCard(contentPadding = 14.dp) {
                SettingSwitchRow(
                    title = "跨气泡合句翻译",
                    subtitle = "相邻半句（如韩/日省略号或连词结尾）合并译完再切回，语序更连贯",
                    checked = settings.mergeSplitBubbles,
                    onCheckedChange = { v -> onUpdate { it.copy(mergeSplitBubbles = v) } }
                )
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                SettingSwitchRow(
                    title = "双步口语润色（精译模式）",
                    subtitle = "译后再去一遍翻译腔（更地道，耗时约 +1 秒；也可长按单个气泡按需润色）",
                    checked = settings.enablePolishPass,
                    onCheckedChange = { v -> onUpdate { it.copy(enablePolishPass = v) } }
                )
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                Spacer(Modifier.height(10.dp))
                Text("采样温度（越高越灵动，过低偏平淡）", style = ty.bodySmall, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.0f to "稳重 (0.0)", 0.22f to "自然 (0.22)", 0.42f to "生动 (0.42)").forEach { (temp, label) ->
                        FilterChip(
                            selected = kotlin.math.abs(settings.temperature - temp) < 0.05f,
                            onClick = { onUpdate { it.copy(temperature = temp) } },
                            label = { Text(label, style = ty.labelMedium) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = settings.customStyleNote,
                    onValueChange = { v -> onUpdate { it.copy(customStyleNote = v) } },
                    label = { Text("角色关系与口吻锚点（随当前作品保存）") },
                    placeholder = { Text("例：女主叫男主前辈且全程用敬语，语气克制暧昧", style = ty.bodySmall) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = false,
                    maxLines = 3
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onClearContext,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("清空「${activeProfile.name}」的跨页语境记忆")
                }
            }
        }

        // Rendering & Overlay
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("排版与显示", style = ty.labelMedium, color = cs.primary, modifier = Modifier.padding(start = 4.dp))
            SectionCard(contentPadding = 14.dp) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LayoutStyle.entries.forEach { st ->
                        FilterChip(
                            selected = settings.layoutStyle == st,
                            onClick = { onUpdate { it.copy(layoutStyle = st) } },
                            label = { Text(st.displayName, style = ty.labelMedium) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("彩底 / 框外文字样式", style = ty.bodySmall, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FreeTextStyle.entries.forEach { ft ->
                        FilterChip(
                            selected = settings.freeTextStyle == ft,
                            onClick = { onUpdate { it.copy(freeTextStyle = ft) } },
                            label = { Text(ft.displayName, style = ty.labelMedium) }
                        )
                    }
                }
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
                    subtitle = "滑动停稳约 0.8–1.5 秒自动翻译新画面（默认关闭）",
                    checked = settings.autoTranslateOnScroll,
                    onCheckedChange = { v -> onUpdate { it.copy(autoTranslateOnScroll = v) } }
                )
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                SettingSwitchRow(
                    title = "悬浮球闲置半透明",
                    subtitle = "3.5 秒未操作自动淡出至 42%，减少遮挡",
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

        // Glossary (scoped to active series profile)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("术语表 · ${activeProfile.name}", style = ty.labelMedium, color = cs.primary, modifier = Modifier.padding(start = 4.dp))
            SectionCard(contentPadding = 14.dp) {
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
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = "添加")
                    }
                }
                if (settings.glossary.isEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("暂无词条。长按任意译文气泡也可快捷加入当前作品。", style = ty.bodySmall, color = cs.onSurfaceVariant)
                } else {
                    Spacer(Modifier.height(8.dp))
                    settings.glossary.forEachIndexed { idx, entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${entry.source}  →  ${entry.target}", modifier = Modifier.weight(1f), style = ty.bodyMedium)
                            IconButton(onClick = { onRemoveGlossary(entry.source) }) {
                                Icon(Icons.Outlined.Close, contentDescription = "删除", tint = cs.onSurfaceVariant)
                            }
                        }
                        if (idx < settings.glossary.lastIndex) {
                            HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                        }
                    }
                }
            }
        }

        // Performance
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("性能与内存", style = ty.labelMedium, color = cs.primary, modifier = Modifier.padding(start = 4.dp))
            SectionCard(contentPadding = 14.dp) {
                Text("推理线程数：${settings.llmThreads} 核", style = ty.bodyMedium)
                Slider(
                    value = settings.llmThreads.toFloat(),
                    onValueChange = { v -> onUpdate { it.copy(llmThreads = v.toInt()) } },
                    valueRange = 2f..8f,
                    steps = 5
                )
                Text("闲置释放模型：${settings.idleUnloadMinutes} 分钟", style = ty.bodyMedium)
                Slider(
                    value = settings.idleUnloadMinutes.toFloat(),
                    onValueChange = { v -> onUpdate { it.copy(idleUnloadMinutes = v.toInt()) } },
                    valueRange = 1f..15f,
                    steps = 13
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

        Spacer(Modifier.height(92.dp))
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
