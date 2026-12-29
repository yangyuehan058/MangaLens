package com.mangalens.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mangalens.app.core.DeviceProfile
import com.mangalens.app.core.DeviceProfiler
import com.mangalens.app.core.DownloadRoute
import com.mangalens.app.core.FitLevel
import com.mangalens.app.core.ModelSpec
import com.mangalens.app.core.TranslationRunMode
import com.mangalens.app.modelhub.DownloadTaskState
import com.mangalens.app.ui.components.LeadingIconBox
import com.mangalens.app.ui.components.MochiIconTile
import com.mangalens.app.ui.components.SectionHeader
import com.mangalens.app.ui.components.SegmentedPillRow
import com.mangalens.app.ui.components.StatusBadge
import com.mangalens.app.ui.components.TaskProgressCard
import com.mangalens.app.ui.theme.MotionTokens
import com.mangalens.app.ui.theme.SectionCard
import com.mangalens.app.ui.theme.TileBlue
import com.mangalens.app.ui.theme.TileGreen
import com.mangalens.app.ui.theme.TileIndigo
import com.mangalens.app.ui.theme.TileOrange
import com.mangalens.app.ui.theme.TileTeal
import com.mangalens.app.ui.theme.StatusOkBgDark
import com.mangalens.app.ui.theme.StatusOkBgLight
import com.mangalens.app.ui.theme.StatusOkDark
import com.mangalens.app.ui.theme.StatusOkLight
import com.mangalens.app.ui.theme.StatusWarnBgDark
import com.mangalens.app.ui.theme.StatusWarnBgLight
import com.mangalens.app.ui.theme.StatusWarnDark
import com.mangalens.app.ui.theme.StatusWarnLight

@Composable
fun ModelHubScreen(
    deviceProfile: DeviceProfile,
    listState: LazyListState = rememberLazyListState(),
    catalog: List<ModelSpec>,
    installedIds: Set<String>,
    activeLlmId: String,
    translationRunMode: TranslationRunMode = TranslationRunMode.SINGLE,
    dualFastModelId: String = "nmt-opus-fast-int8",
    dualRefinedModelId: String = "tx-hymt3-1.8b-q4km",
    downloadRoute: DownloadRoute,
    routeLatencies: Map<DownloadRoute, Long>,
    isProbingRoutes: Boolean,
    installedStorageBytes: Long,
    tasks: Map<String, DownloadTaskState>,
    onChangeDownloadRoute: (DownloadRoute) -> Unit,
    onProbeRoutes: () -> Unit,
    onDownload: (ModelSpec) -> Unit,
    onPause: (String) -> Unit,
    onActivate: (ModelSpec) -> Unit,
    onSetDualSlot: (ModelSpec) -> Unit = {},
    onToggleRunMode: (TranslationRunMode) -> Unit = {},
    onUninstall: (ModelSpec) -> Unit,
    onImportLocalGguf: (Uri) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onImportLocalGguf(uri) }

    val llms = catalog.filter { it.category == "translation_llm" }
    val ocrPacks = catalog.filter { it.category == "ocr_pack" }

    var activeSection by rememberSaveable { mutableIntStateOf(0) } // 0 = 翻译模型, 1 = OCR 识别
    var llmFilter by rememberSaveable { mutableStateOf(LlmFilter.ALL) }
    var ocrFilter by rememberSaveable { mutableStateOf(OcrFilter.ALL) }

    val ocrRouting = remember(installedIds) { computeOcrRouting(installedIds) }
    val filteredLlms = remember(llms, llmFilter) {
        when (llmFilter) {
            LlmFilter.ALL -> llms
            LlmFilter.FAST -> llms.filter { it.engine == "onnx_nmt" }
            LlmFilter.LIGHT -> llms.filter { it.engine == "llama_cpp" && it.sizeBytes < 2_000_000_000L }
            LlmFilter.MID -> llms.filter { it.engine == "llama_cpp" && it.sizeBytes in 2_000_000_000L..3_999_999_999L }
            LlmFilter.FLAGSHIP -> llms.filter { it.engine == "llama_cpp" && it.sizeBytes >= 4_000_000_000L }
        }
    }
    val filteredOcr = remember(ocrPacks, ocrFilter, ocrRouting) {
        when (ocrFilter) {
            OcrFilter.ALL -> ocrPacks
            OcrFilter.ACTIVE -> ocrPacks.filter { ocrRouting.rolesById[it.id]?.isNotEmpty() == true }
            OcrFilter.CJK -> ocrPacks.filter { it.supportedSourceLangs.any { l -> l == "ja" || l == "zh-Hans" || l == "zh-Hant" } }
            OcrFilter.KO_EN -> ocrPacks.filter { it.supportedSourceLangs.any { l -> l == "ko" || l == "en" } }
            OcrFilter.LATIN -> ocrPacks.filter { it.supportedSourceLangs.any { l -> l == "fr" || l == "es" } }
        }
    }

    val fastSpec = llms.firstOrNull { it.id == dualFastModelId && it.id in installedIds }
        ?: llms.firstOrNull { it.engine == "onnx_nmt" && it.id in installedIds }
    val refSpec = llms.firstOrNull { it.id == dualRefinedModelId && it.id in installedIds }
        ?: llms.firstOrNull { it.engine == "llama_cpp" && it.id in installedIds }
    val installedMb = installedStorageBytes / (1024f * 1024f)
    val totalSpacePoolMb = (installedMb + deviceProfile.freeStorageMB).coerceAtLeast(1f)
    val usageRatio = (installedMb / totalSpacePoolMb).coerceIn(0f, 1f)

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("模型", style = ty.headlineMedium)
                OutlinedButton(
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(0.8.dp, cs.outlineVariant)
                ) {
                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("导入 .gguf", style = ty.labelMedium)
                }
            }
            Spacer(Modifier.height(14.dp))
            SectionCard(contentPadding = 16.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricItem("运行内存", String.format("%.1f GB", deviceProfile.totalRamMB / 1024.0))
                    MetricItem("可用空间", String.format("%.1f GB", deviceProfile.freeStorageMB / 1024.0))
                    MetricItem("已装模型", formatSize(installedStorageBytes))
                    MetricItem("指令集", deviceProfile.primaryAbi)
                }
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { usageRatio },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = cs.primary,
                    trackColor = cs.surfaceContainerHigh
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    "本机模型占用约 ${formatSize(installedStorageBytes)} · 共用 llama.cpp / ONNX Runtime 底座",
                    style = ty.labelSmall,
                    color = cs.onSurfaceVariant
                )
            }
        }

        item {
            DownloadRouteCard(
                selected = downloadRoute,
                latencies = routeLatencies,
                isProbing = isProbingRoutes,
                onSelect = onChangeDownloadRoute,
                onProbe = onProbeRoutes
            )
        }

        item {
            // Side-by-side directory switcher to keep browsing compact
            SegmentedPillRow(
                labels = listOf("翻译模型 (${llms.size})", "OCR 识别 (${ocrPacks.size})"),
                selectedIndex = activeSection,
                onSelect = { activeSection = it },
                height = 42.dp
            )
        }

        if (activeSection == 0) {
            item {
                DualTrackConfigCard(
                    runMode = translationRunMode,
                    fastSpec = fastSpec,
                    refinedSpec = refSpec,
                    totalRamMB = deviceProfile.totalRamMB,
                    onSelectRunMode = onToggleRunMode
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader("翻译模型（按算力档位筛选）", icon = Icons.Outlined.Memory)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LlmFilter.entries.forEach { f ->
                            FilterChip(
                                selected = llmFilter == f,
                                onClick = { llmFilter = f },
                                label = { Text(f.label, style = ty.labelMedium) }
                            )
                        }
                    }
                }
            }

            item {
                SectionCard {
                    if (filteredLlms.isEmpty()) {
                        Text(
                            "该档位暂无模型，请切换上方分类。",
                            style = ty.bodySmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else {
                        filteredLlms.forEachIndexed { idx, spec ->
                            val dualTag = when {
                                translationRunMode != TranslationRunMode.DUAL_PARALLEL -> null
                                spec.id in installedIds && spec.id == fastSpec?.id -> "粗译轨"
                                spec.id in installedIds && spec.id == refSpec?.id -> "精译轨"
                                else -> null
                            }
                            ModelRow(
                                spec = spec,
                                fit = DeviceProfiler.evaluateFit(deviceProfile, spec),
                                installed = spec.id in installedIds,
                                isActive = if (translationRunMode == TranslationRunMode.DUAL_PARALLEL) {
                                    dualTag != null
                                } else {
                                    spec.id == activeLlmId && spec.id in installedIds
                                },
                                activeLabel = dualTag ?: "使用中",
                                secondarySlotActionLabel = when {
                                    spec.id !in installedIds -> null
                                    translationRunMode == TranslationRunMode.DUAL_PARALLEL && spec.engine == "onnx_nmt" && spec.id != fastSpec?.id -> "设为粗译轨"
                                    translationRunMode == TranslationRunMode.DUAL_PARALLEL && spec.engine == "llama_cpp" && spec.id != refSpec?.id -> "设为精译轨"
                                    else -> null
                                },
                                task = tasks[spec.id],
                                onDownload = { onDownload(spec) },
                                onPause = { onPause(spec.id) },
                                onActivate = {
                                    if (translationRunMode == TranslationRunMode.DUAL_PARALLEL) onSetDualSlot(spec)
                                    else onActivate(spec)
                                },
                                onUninstall = { onUninstall(spec) }
                            )
                            if (idx < filteredLlms.lastIndex) {
                                HorizontalDivider(Modifier.padding(start = 62.dp, end = 16.dp), 0.5.dp, cs.outlineVariant)
                            }
                        }
                    }
                }
            }
        } else {
            item {
                OcrRoutingSummaryCard(routing = ocrRouting)
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader("OCR 识别包（按语种筛选）", icon = Icons.Outlined.DocumentScanner)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OcrFilter.entries.forEach { f ->
                            FilterChip(
                                selected = ocrFilter == f,
                                onClick = { ocrFilter = f },
                                label = { Text(f.label, style = ty.labelMedium) }
                            )
                        }
                    }
                }
            }

            item {
                SectionCard {
                    if (filteredOcr.isEmpty()) {
                        Text(
                            "该筛选下暂无 OCR 包。",
                            style = ty.bodySmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else {
                        filteredOcr.forEachIndexed { idx, spec ->
                            val isInstalled = spec.id in installedIds
                            val activeRoles = ocrRouting.rolesById[spec.id].orEmpty()
                            val isOcrActive = isInstalled && activeRoles.isNotEmpty()
                            val ocrBadgeLabel = when {
                                spec.comingSoon -> "即将支持"
                                isOcrActive -> "生效·${activeRoles.joinToString("/")}"
                                spec.isBuiltin -> "内置·备用"
                                isInstalled -> "已装·备用"
                                else -> null
                            }
                            ModelRow(
                                spec = spec,
                                fit = DeviceProfiler.evaluateFit(deviceProfile, spec),
                                installed = isInstalled,
                                isActive = isOcrActive,
                                activeLabel = ocrBadgeLabel ?: "使用中",
                                overrideStatusText = ocrBadgeLabel,
                                overrideStatusActive = isOcrActive,
                                task = tasks[spec.id],
                                onDownload = { onDownload(spec) },
                                onPause = { onPause(spec.id) },
                                onActivate = {},
                                onUninstall = { onUninstall(spec) }
                            )
                            if (idx < filteredOcr.lastIndex) {
                                HorizontalDivider(Modifier.padding(start = 62.dp, end = 16.dp), 0.5.dp, cs.outlineVariant)
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(104.dp)) }
    }
}

@Composable
private fun DownloadRouteCard(
    selected: DownloadRoute,
    latencies: Map<DownloadRoute, Long>,
    isProbing: Boolean,
    onSelect: (DownloadRoute) -> Unit,
    onProbe: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val routes = DownloadRoute.entries

    SectionCard(contentPadding = 14.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                MochiIconTile(
                    icon = Icons.Outlined.CloudQueue,
                    backgroundColor = TileBlue,
                    size = 32.dp
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("下载线路", style = ty.titleSmall)
                    Text(
                        selected.description,
                        style = ty.labelSmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
            TextButton(onClick = onProbe, enabled = !isProbing) {
                Icon(Icons.Outlined.Speed, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (isProbing) "测速中…" else "测延迟", style = ty.labelSmall)
            }
        }

        Spacer(Modifier.height(10.dp))

        SegmentedPillRow(
            labels = routes.map { it.shortName },
            subLabels = routes.map { route ->
                if (route == DownloadRoute.AUTO) null
                else latencies[route]?.let { ms -> if (ms >= 0) "${ms}ms" else "超时" }
            },
            selectedIndex = routes.indexOf(selected),
            onSelect = { onSelect(routes[it]) },
            height = if (latencies.isNotEmpty()) 48.dp else 40.dp
        )
    }
}

@Composable
private fun MetricItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(value, style = MaterialTheme.typography.titleSmall)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DualTrackConfigCard(
    runMode: TranslationRunMode,
    fastSpec: ModelSpec?,
    refinedSpec: ModelSpec?,
    totalRamMB: Long,
    onSelectRunMode: (TranslationRunMode) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val isDark = cs.background.red < 0.3f
    val okColor = if (isDark) StatusOkDark else StatusOkLight
    val okBg = if (isDark) StatusOkBgDark else StatusOkBgLight
    val warnColor = if (isDark) StatusWarnDark else StatusWarnLight
    val warnBg = if (isDark) StatusWarnBgDark else StatusWarnBgLight

    SectionCard(contentPadding = 14.dp) {
        Text("运行模式", style = ty.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            runMode.description,
            style = ty.labelSmall,
            color = cs.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        SegmentedPillRow(
            labels = TranslationRunMode.entries.map { it.shortName },
            selectedIndex = TranslationRunMode.entries.indexOf(runMode),
            onSelect = { onSelectRunMode(TranslationRunMode.entries[it]) },
            height = 40.dp
        )
        if (runMode == TranslationRunMode.DUAL_PARALLEL) {
            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("粗译轨 (极速 ONNX)", style = ty.labelSmall, color = cs.onSurfaceVariant)
                    StatusBadge(
                        text = fastSpec?.let { "已装 · ${it.quantization}" } ?: "请先下载下方极速包",
                        containerColor = if (fastSpec != null) okBg else warnBg,
                        contentColor = if (fastSpec != null) okColor else warnColor
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("精译轨 (GGUF 大模型)", style = ty.labelSmall, color = cs.onSurfaceVariant)
                    StatusBadge(
                        text = refinedSpec?.let { "已装 · ${it.quantization}" } ?: "请先下载任一 GGUF",
                        containerColor = if (refinedSpec != null) okBg else warnBg,
                        contentColor = if (refinedSpec != null) okColor else warnColor
                    )
                }
            }
            if (totalRamMB < 5800L) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "提示：当前运行内存 < 6GB，双轨同时驻留可能偏紧；如遇闪退建议改用单模型模式。",
                    style = ty.labelSmall,
                    color = warnColor
                )
            }
        }
    }
}

private enum class LlmFilter(val label: String) {
    ALL("全部"),
    FAST("极速秒译"),
    LIGHT("轻量 ≤2B"),
    MID("进阶 4B"),
    FLAGSHIP("旗舰 7B")
}

private enum class OcrFilter(val label: String) {
    ALL("全部"),
    ACTIVE("生效中"),
    CJK("日 / 中"),
    KO_EN("韩 / 英"),
    LATIN("法 / 西")
}

private data class OcrRoutingSummary(
    val cjkLabel: String,
    val koLabel: String,
    val enLabel: String,
    val latinLabel: String,
    val rolesById: Map<String, List<String>>
)

/**
 * Mirrors PpOcrEngine.getRecForLang() priority rules exactly so UI badges
 * always show the true winning recognizer per language.
 */
private fun computeOcrRouting(installedIds: Set<String>): OcrRoutingSummary {
    val hasManga = "ocr-ppv6-manga" in installedIds
    val hasV6Med = "ocr-ppv6-medium-rec" in installedIds
    val hasV6Small = "ocr-ppv6-small-rec" in installedIds
    val hasLatin = "ocr-latin-ppv5" in installedIds

    val (cjkId, cjkLabel) = when {
        hasManga -> "ocr-ppv6-manga" to "v6_manga"
        hasV6Med -> "ocr-ppv6-medium-rec" to "v6 Medium"
        hasV6Small -> "ocr-ppv6-small-rec" to "v6 Small"
        else -> "ocr-ppv5-cjk-builtin" to "内置 v5"
    }
    val koId = "ocr-ko-builtin"
    val koLabel = "内置 v5 韩"
    val (enId, enLabel) = when {
        hasV6Med -> "ocr-ppv6-medium-rec" to "v6 Medium"
        hasV6Small -> "ocr-ppv6-small-rec" to "v6 Small"
        else -> "ocr-en-builtin" to "内置 v5 英"
    }
    val (latinId, latinLabel) = when {
        hasV6Med -> "ocr-ppv6-medium-rec" to "v6 Medium"
        hasV6Small -> "ocr-ppv6-small-rec" to "v6 Small"
        hasLatin -> "ocr-latin-ppv5" to "Latin v5"
        else -> "ocr-ppv5-cjk-builtin" to "内置 v5"
    }

    val roles = linkedMapOf<String, MutableList<String>>()
    roles.getOrPut(cjkId) { mutableListOf() }.add("日/中")
    roles.getOrPut(koId) { mutableListOf() }.add("韩")
    roles.getOrPut(enId) { mutableListOf() }.add("英")
    roles.getOrPut(latinId) { mutableListOf() }.add("法/西")

    return OcrRoutingSummary(
        cjkLabel = cjkLabel,
        koLabel = koLabel,
        enLabel = enLabel,
        latinLabel = latinLabel,
        rolesById = roles
    )
}

@Composable
private fun OcrRoutingSummaryCard(routing: OcrRoutingSummary) {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val isDark = cs.background.red < 0.3f
    val okColor = if (isDark) StatusOkDark else StatusOkLight
    val okBg = if (isDark) StatusOkBgDark else StatusOkBgLight

    SectionCard(contentPadding = 14.dp) {
        Text("当前实际生效（下载新包后自动切换）", style = ty.titleSmall)
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OcrRouteChip("日/中", routing.cjkLabel, okBg, okColor, Modifier.weight(1f))
            OcrRouteChip("韩语", routing.koLabel, cs.surfaceContainerHigh, cs.onSurface, Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OcrRouteChip("英语", routing.enLabel, okBg, okColor, Modifier.weight(1f))
            OcrRouteChip("法/西", routing.latinLabel, okBg, okColor, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "说明：PP-OCRv6 基础 50 语与 v6_manga 均不含韩文谚文，因此韩漫始终使用内置 PP-OCRv5 韩文包；其他语种按更高优先级自动替换。",
            style = ty.labelSmall,
            color = cs.onSurfaceVariant
        )
    }
}

@Composable
private fun OcrRouteChip(
    lang: String,
    pack: String,
    bg: androidx.compose.ui.graphics.Color,
    fg: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(lang, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StatusBadge(text = pack, containerColor = bg, contentColor = fg)
    }
}

@Composable
private fun ModelRow(
    spec: ModelSpec,
    fit: FitLevel,
    installed: Boolean,
    isActive: Boolean,
    activeLabel: String = "使用中",
    overrideStatusText: String? = null,
    overrideStatusActive: Boolean = false,
    secondarySlotActionLabel: String? = null,
    task: DownloadTaskState?,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onActivate: () -> Unit,
    onUninstall: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val isDark = cs.background.red < 0.3f
    val okColor = if (isDark) StatusOkDark else StatusOkLight
    val okBg = if (isDark) StatusOkBgDark else StatusOkBgLight
    val warnColor = if (isDark) StatusWarnDark else StatusWarnLight
    val warnBg = if (isDark) StatusWarnBgDark else StatusWarnBgLight

    val badgeText = overrideStatusText ?: when {
        spec.comingSoon -> "即将支持"
        spec.isBuiltin -> "已内置"
        isActive -> activeLabel
        else -> fit.label
    }
    val (badgeBg, badgeFg) = when {
        overrideStatusText != null -> {
            if (overrideStatusActive) okBg to okColor
            else cs.surfaceContainerHigh to cs.onSurfaceVariant
        }
        spec.comingSoon -> cs.surfaceContainerHigh to cs.onSurfaceVariant
        spec.isBuiltin || isActive -> okBg to okColor
        fit == FitLevel.RECOMMENDED || fit == FitLevel.SMOOTH -> okBg to okColor
        else -> warnBg to warnColor
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(MotionTokens.settle())
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            MochiIconTile(
                icon = when {
                    spec.engine == "onnx_nmt" -> Icons.Outlined.Bolt
                    spec.category == "translation_llm" -> Icons.Outlined.AutoAwesome
                    else -> Icons.Outlined.DocumentScanner
                },
                backgroundColor = when {
                    isActive || spec.isBuiltin -> TileGreen
                    spec.engine == "onnx_nmt" -> TileOrange
                    spec.category == "translation_llm" -> TileIndigo
                    else -> TileTeal
                },
                size = 34.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(spec.displayName, style = ty.titleSmall, modifier = Modifier.weight(1f))
                    StatusBadge(badgeText, badgeBg, badgeFg)
                }
                Text(spec.description, style = ty.bodySmall, color = cs.onSurfaceVariant)
                Text(
                    "${formatSize(spec.sizeBytes)} · ${spec.quantization}" +
                        if (spec.badge.isNotBlank() && !spec.isBuiltin && !spec.comingSoon) " · ${spec.badge}" else "",
                    style = ty.labelSmall,
                    color = cs.onSurfaceVariant
                )
            }
        }

        val isActiveTask = task?.status == DownloadTaskState.Status.DOWNLOADING || task?.status == DownloadTaskState.Status.VERIFYING
        if (isActiveTask && task != null) {
            val isVerifying = task.status == DownloadTaskState.Status.VERIFYING
            TaskProgressCard(
                title = if (isVerifying) "正在校验文件完整性…" else "正在下载模型",
                progress = if (isVerifying) null else task.progress,
                status = if (isVerifying) "SHA-256 校验" else task.activeSourceName,
                rate = if (!isVerifying && task.speedBytesPerSec > 0) "${formatSize(task.speedBytesPerSec)}/s" else null,
                action = if (!isVerifying) {
                    {
                        OutlinedButton(onClick = onPause, shape = RoundedCornerShape(10.dp)) {
                            Icon(Icons.Outlined.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("暂停", style = ty.labelMedium)
                        }
                    }
                } else null
            )
        } else if (task?.status == DownloadTaskState.Status.FAILED) {
            Text(
                "下载失败：${task.message}",
                style = ty.labelSmall,
                color = warnColor,
                modifier = Modifier.padding(start = 48.dp)
            )
        }

        if (!spec.comingSoon && !spec.isBuiltin && task?.status != DownloadTaskState.Status.DOWNLOADING && task?.status != DownloadTaskState.Status.VERIFYING) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (installed) {
                    if (spec.category == "translation_llm" && !isActive) {
                        TextButton(onClick = onActivate) {
                            Text(secondarySlotActionLabel ?: "设为默认")
                        }
                    }
                    IconButton(onClick = onUninstall, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "卸载",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    Button(onClick = onDownload, shape = RoundedCornerShape(11.dp)) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            when (task?.status) {
                                DownloadTaskState.Status.PAUSED -> "继续"
                                DownloadTaskState.Status.FAILED -> "重试"
                                else -> "下载"
                            },
                            style = ty.labelMedium
                        )
                    }
                }
            }
        }
    }
}

private fun formatSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024) String.format("%.2f GB", mb / 1024.0)
    else String.format("%.1f MB", mb)
}
