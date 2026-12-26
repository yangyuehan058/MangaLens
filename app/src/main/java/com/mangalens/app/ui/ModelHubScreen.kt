package com.mangalens.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mangalens.app.core.DeviceProfile
import com.mangalens.app.core.DeviceProfiler
import com.mangalens.app.core.FitLevel
import com.mangalens.app.core.ModelSpec
import com.mangalens.app.modelhub.DownloadTaskState
import com.mangalens.app.ui.theme.SectionCard
import com.mangalens.app.ui.theme.StatusOkDark
import com.mangalens.app.ui.theme.StatusOkLight
import com.mangalens.app.ui.theme.StatusWarnDark
import com.mangalens.app.ui.theme.StatusWarnLight

@Composable
fun ModelHubScreen(
    deviceProfile: DeviceProfile,
    catalog: List<ModelSpec>,
    installedIds: Set<String>,
    activeLlmId: String,
    installedStorageBytes: Long,
    tasks: Map<String, DownloadTaskState>,
    onDownload: (ModelSpec) -> Unit,
    onPause: (String) -> Unit,
    onActivate: (ModelSpec) -> Unit,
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

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("模型", style = ty.headlineLarge)
                OutlinedButton(
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("导入 .gguf", style = ty.labelMedium)
                }
            }
            Spacer(Modifier.height(14.dp))
            SectionCard(contentPadding = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricItem("内存", String.format("%.1f GB", deviceProfile.totalRamMB / 1024.0))
                    MetricItem("可用空间", String.format("%.1f GB", deviceProfile.freeStorageMB / 1024.0))
                    MetricItem("已占用", formatSize(installedStorageBytes))
                    MetricItem("架构", deviceProfile.primaryAbi)
                }
            }
        }

        item {
            Text(
                "翻译模型 (GGUF)",
                style = ty.labelMedium,
                color = cs.primary,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        item {
            SectionCard {
                llms.forEachIndexed { idx, spec ->
                    ModelRow(
                        spec = spec,
                        fit = DeviceProfiler.evaluateFit(deviceProfile, spec),
                        installed = spec.id in installedIds,
                        isActive = spec.id == activeLlmId && spec.id in installedIds,
                        task = tasks[spec.id],
                        onDownload = { onDownload(spec) },
                        onPause = { onPause(spec.id) },
                        onActivate = { onActivate(spec) },
                        onUninstall = { onUninstall(spec) }
                    )
                    if (idx < llms.lastIndex) {
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), 0.5.dp, cs.outlineVariant)
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "OCR 扩展识别包 (ONNX)",
                    style = ty.labelMedium,
                    color = cs.primary,
                    modifier = Modifier.padding(start = 4.dp)
                )
                Text(
                    "基础检测器与韩 / 日 / 英 / 中识别已随包内置。",
                    style = ty.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
        }

        item {
            SectionCard {
                ocrPacks.forEachIndexed { idx, spec ->
                    ModelRow(
                        spec = spec,
                        fit = DeviceProfiler.evaluateFit(deviceProfile, spec),
                        installed = spec.id in installedIds,
                        isActive = false,
                        task = tasks[spec.id],
                        onDownload = { onDownload(spec) },
                        onPause = { onPause(spec.id) },
                        onActivate = {},
                        onUninstall = { onUninstall(spec) }
                    )
                    if (idx < ocrPacks.lastIndex) {
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), 0.5.dp, cs.outlineVariant)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(92.dp)) }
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
private fun ModelRow(
    spec: ModelSpec,
    fit: FitLevel,
    installed: Boolean,
    isActive: Boolean,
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
    val warnColor = if (isDark) StatusWarnDark else StatusWarnLight

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(spec.displayName, style = ty.titleSmall, modifier = Modifier.weight(1f))
            Text(
                text = listOfNotNull(spec.badge.takeIf { it.isNotBlank() }, fit.label).joinToString(" · "),
                style = ty.labelSmall,
                color = when (fit) {
                    FitLevel.RECOMMENDED, FitLevel.SMOOTH -> okColor
                    else -> warnColor
                }
            )
        }

        Text(spec.description, style = ty.bodySmall, color = cs.onSurfaceVariant)
        Text(
            "${formatSize(spec.sizeBytes)} · ${spec.quantization} · ${spec.license}",
            style = ty.labelSmall,
            color = cs.onSurfaceVariant
        )

        if (task != null && (task.status == DownloadTaskState.Status.DOWNLOADING || task.status == DownloadTaskState.Status.VERIFYING)) {
            LinearProgressIndicator(
                progress = { task.progress },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp))
            )
            Text(
                "${task.activeSourceName} · ${(task.progress * 100).toInt()}%" +
                    if (task.speedBytesPerSec > 0) " · ${formatSize(task.speedBytesPerSec)}/s" else "",
                style = ty.labelSmall,
                color = cs.onSurfaceVariant
            )
        } else if (task?.status == DownloadTaskState.Status.FAILED) {
            Text("下载失败：${task.message}", style = ty.labelSmall, color = warnColor)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (installed) {
                if (spec.category == "translation_llm") {
                    if (isActive) {
                        Text(
                            "使用中",
                            style = ty.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = okColor,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    } else {
                        TextButton(onClick = onActivate) { Text("设为默认") }
                    }
                } else {
                    Text(
                        "已安装",
                        style = ty.labelMedium,
                        color = okColor,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
                IconButton(onClick = onUninstall, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "卸载",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else if (task?.status == DownloadTaskState.Status.DOWNLOADING) {
                OutlinedButton(onClick = onPause, shape = RoundedCornerShape(10.dp)) {
                    Icon(Icons.Outlined.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("暂停", style = ty.labelMedium)
                }
            } else {
                Button(onClick = onDownload, shape = RoundedCornerShape(10.dp)) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (task?.status == DownloadTaskState.Status.PAUSED) "继续" else "下载",
                        style = ty.labelMedium
                    )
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
