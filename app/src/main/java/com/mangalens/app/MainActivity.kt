package com.mangalens.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.mangalens.app.core.DeviceProfiler
import com.mangalens.app.core.ThemeMode
import com.mangalens.app.core.TranslationRunMode
import com.mangalens.app.service.ScreenCaptureService
import com.mangalens.app.ui.DebugTestScreen
import com.mangalens.app.ui.HomeScreen
import com.mangalens.app.ui.ModelHubScreen
import com.mangalens.app.ui.OnboardingScreen
import com.mangalens.app.ui.SettingsScreen
import com.mangalens.app.ui.components.CapsuleNavItem
import com.mangalens.app.ui.components.FloatingCapsuleNavBar
import com.mangalens.app.ui.components.MochiCompactFloatingTopBar
import com.mangalens.app.ui.components.SplashIntroOverlay
import com.mangalens.app.ui.theme.LocalMochiBackdrop
import com.mangalens.app.ui.theme.MangaLensTheme
import com.mangalens.app.ui.theme.MotionTokens
import com.mangalens.app.ui.theme.mochiBackdropSource
import com.mangalens.app.ui.theme.rememberMochiBackdrop
import com.mangalens.app.ui.theme.rememberReduceMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val NavItems = listOf(
    CapsuleNavItem("首页", Icons.Rounded.Home, Icons.Outlined.Home),
    CapsuleNavItem("模型", Icons.Rounded.Inventory2, Icons.Outlined.Inventory2),
    CapsuleNavItem("实测", Icons.Rounded.Science, Icons.Outlined.Science),
    CapsuleNavItem("偏好", Icons.Rounded.Tune, Icons.Outlined.Tune)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as MangaLensApp

        setContent {
            var selectedTab by rememberSaveable { mutableIntStateOf(0) }
            var showSplash by rememberSaveable { mutableStateOf(true) }
            val uiScope = rememberCoroutineScope()
            val settings by app.settingsStore.state.collectAsState()
            val catalog by app.modelRegistry.catalog.collectAsState()
            val installedIds by app.modelRegistry.installedIds.collectAsState()
            val tasks by app.modelDownloader.tasks.collectAsState()
            val routeLatencies by app.modelDownloader.routeLatencies.collectAsState()
            val isProbingRoutes by app.modelDownloader.isProbingRoutes.collectAsState()
            val isRunning by ScreenCaptureService.isRunning.collectAsState()
            var hasOverlay by remember { mutableStateOf(Settings.canDrawOverlays(this)) }
            var contextRev by remember { mutableIntStateOf(0) }
            val homeScroll = rememberScrollState()
            val modelsListState = rememberLazyListState()
            val debugScroll = rememberScrollState()
            val settingsScroll = rememberScrollState()
            var navCollapsed by remember { mutableStateOf(false) }

            LaunchedEffect(selectedTab) {
                navCollapsed = false
                var lastKey = 0
                var lastOff = 0
                var initialized = false
                snapshotFlow {
                    when (selectedTab) {
                        0 -> 0 to homeScroll.value
                        1 -> modelsListState.firstVisibleItemIndex to modelsListState.firstVisibleItemScrollOffset
                        2 -> 0 to debugScroll.value
                        else -> 0 to settingsScroll.value
                    }
                }.distinctUntilChanged().collect { (idx, off) ->
                    if (!initialized) {
                        initialized = true
                        lastKey = idx
                        lastOff = off
                        return@collect
                    }
                    val atTop = idx == 0 && off < 48
                    val scrolledDown = idx > lastKey || (idx == lastKey && off - lastOff > 22)
                    val scrolledUp = idx < lastKey || (idx == lastKey && lastOff - off > 14)
                    when {
                        atTop -> navCollapsed = false
                        scrolledDown && (idx > 0 || off > 120) -> navCollapsed = true
                        scrolledUp -> navCollapsed = false
                    }
                    lastKey = idx
                    lastOff = off
                }
            }

            val contextPairs = remember(settings.activeSeriesId, selectedTab, contextRev) {
                app.pipeline.getContextMemorySnapshot(settings.activeSeriesId)
            }

            val deviceProfile = remember(installedIds) { DeviceProfiler.inspect(this) }
            val installedBytes = remember(installedIds, tasks) { app.modelRegistry.installedSizeBytes() }
            val activeModel = remember(settings.activeLlmModelId, installedIds, catalog) {
                app.modelRegistry.getActiveLlmSpec(settings.activeLlmModelId)
            }
            val dualFastModel = remember(settings.dualFastModelId, installedIds, catalog) {
                app.modelRegistry.getInstalledFastSpec(settings.dualFastModelId)
            }
            val dualRefinedModel = remember(settings.dualRefinedModelId, installedIds, catalog) {
                app.modelRegistry.getInstalledRefinedSpec(settings.dualRefinedModelId)
            }
            val isNmtOnly = settings.translationRunMode == TranslationRunMode.SINGLE &&
                activeModel?.engine == "onnx_nmt"

            val showCompactTopBar by remember {
                derivedStateOf {
                    when (selectedTab) {
                        0 -> homeScroll.value > 96
                        1 -> modelsListState.firstVisibleItemIndex > 0 || modelsListState.firstVisibleItemScrollOffset > 96
                        2 -> debugScroll.value > 96
                        else -> settingsScroll.value > 96
                    }
                }
            }

            val isDarkNow = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            val rootView = LocalView.current
            SideEffect {
                WindowCompat.getInsetsController(window, rootView).apply {
                    isAppearanceLightStatusBars = !isDarkNow
                    isAppearanceLightNavigationBars = !isDarkNow
                }
            }

            MangaLensTheme(
                themeMode = settings.themeMode,
                pureBlackDark = settings.pureBlackDark,
                glassMaterialEnabled = settings.glassMaterialEnabled
            ) {
                val cs = MaterialTheme.colorScheme
                val reduceMotion = rememberReduceMotion()
                val mochiBackdrop = rememberMochiBackdrop()

                val notifLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { }

                LaunchedEffect(settings.onboardingCompleted, showSplash) {
                    if (!showSplash && settings.onboardingCompleted &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED
                    ) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                val overlayLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) {
                    hasOverlay = Settings.canDrawOverlays(this)
                }

                val projectionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) { res ->
                    if (res.resultCode == Activity.RESULT_OK && res.data != null) {
                        ScreenCaptureService.start(this, res.resultCode, res.data!!)
                        Toast.makeText(this, "悬浮球已启动，双击原地翻译", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, "未授予截屏权限", Toast.LENGTH_SHORT).show()
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    if (!settings.onboardingCompleted) {
                        OnboardingScreen(
                            hasOverlayPermission = Settings.canDrawOverlays(this@MainActivity).also { hasOverlay = it },
                            hasInstalledModel = activeModel != null,
                            onRequestOverlayPermission = {
                                overlayLauncher.launch(
                                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                                )
                            },
                            onOpenModelHubAfterFinish = {
                                selectedTab = 1
                                app.settingsStore.setOnboardingCompleted(true)
                            },
                            onFinish = {
                                app.settingsStore.setOnboardingCompleted(true)
                            }
                        )
                    } else {
                        CompositionLocalProvider(LocalMochiBackdrop provides mochiBackdrop) {
                            Surface(
                                modifier = Modifier.fillMaxSize(),
                                color = cs.background
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    // Recorded live backdrop source (floating glass chrome lives OUTSIDE this node)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(cs.background)
                                            .mochiBackdropSource(mochiBackdrop)
                                            .statusBarsPadding()
                                    ) {
                                        AnimatedContent(
                                    targetState = selectedTab,
                                    transitionSpec = {
                                        if (reduceMotion) {
                                            fadeIn(snap()) togetherWith fadeOut(snap())
                                        } else {
                                            (fadeIn(tween(180)) +
                                                slideInVertically(MotionTokens.settle()) { it / 32 }) togetherWith
                                                fadeOut(tween(120))
                                        }
                                    },
                                    label = "tab_content"
                                ) { tab ->
                                    when (tab) {
                                        0 -> HomeScreen(
                                            settings = settings,
                                            scrollState = homeScroll,
                                            activeModel = activeModel,
                                            dualFastModel = dualFastModel,
                                            dualRefinedModel = dualRefinedModel,
                                            contextCount = contextPairs.size,
                                            glossaryCount = settings.glossary.size,
                                            isNmtOnly = isNmtOnly,
                                            isServiceRunning = isRunning,
                                            hasOverlayPermission = Settings.canDrawOverlays(this@MainActivity).also { hasOverlay = it },
                                            onRequestOverlayPermission = {
                                                overlayLauncher.launch(
                                                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                                                )
                                            },
                                            onStartCapture = {
                                                val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                                projectionLauncher.launch(mpm.createScreenCaptureIntent())
                                            },
                                            onStopCapture = { ScreenCaptureService.stop(this@MainActivity) },
                                            onSwitchMode = { app.settingsStore.switchComicMode(it) },
                                            onSwitchRunMode = { rm ->
                                                app.settingsStore.update { it.copy(translationRunMode = rm) }
                                            },
                                            onToggleAutoSwitchRefined = { v ->
                                                app.settingsStore.update { it.copy(autoSwitchToRefined = v) }
                                            },
                                            onSwitchSeries = { id ->
                                                app.settingsStore.switchSeriesProfile(id)
                                                Toast.makeText(this@MainActivity, "已切换作品预设", Toast.LENGTH_SHORT).show()
                                            },
                                            onChangeStyle = { st -> app.settingsStore.update { it.copy(translationStyle = st) } },
                                            onChangeSourceLang = { l -> app.settingsStore.update { it.copy(sourceLang = l) } },
                                            onChangeTargetLang = { l -> app.settingsStore.update { it.copy(targetLang = l) } },
                                            onGoModelHub = { selectedTab = 1 },
                                            onGoTestPage = { selectedTab = 2 },
                                            onGoSettings = { selectedTab = 3 }
                                        )
                                        1 -> ModelHubScreen(
                                            deviceProfile = deviceProfile,
                                            listState = modelsListState,
                                            catalog = catalog,
                                            installedIds = installedIds,
                                            activeLlmId = settings.activeLlmModelId,
                                            translationRunMode = settings.translationRunMode,
                                            dualFastModelId = settings.dualFastModelId,
                                            dualRefinedModelId = settings.dualRefinedModelId,
                                            downloadRoute = settings.downloadRoute,
                                            routeLatencies = routeLatencies,
                                            isProbingRoutes = isProbingRoutes,
                                            installedStorageBytes = installedBytes,
                                            tasks = tasks,
                                            onChangeDownloadRoute = { route ->
                                                app.settingsStore.update { it.copy(downloadRoute = route) }
                                                Toast.makeText(this@MainActivity, "已切换线路：${route.shortName}", Toast.LENGTH_SHORT).show()
                                            },
                                            onProbeRoutes = { app.modelDownloader.probeRoutes() },
                                            onDownload = { app.modelDownloader.startDownload(it, settings.downloadRoute) },
                                            onPause = { app.modelDownloader.pauseDownload(it) },
                                            onActivate = { spec ->
                                                app.settingsStore.update { it.copy(activeLlmModelId = spec.id) }
                                                Toast.makeText(this@MainActivity, "已切换为 ${spec.displayName}", Toast.LENGTH_SHORT).show()
                                            },
                                            onSetDualSlot = { spec ->
                                                if (spec.engine == "onnx_nmt") {
                                                    app.settingsStore.update { it.copy(dualFastModelId = spec.id) }
                                                    Toast.makeText(this@MainActivity, "粗译轨已设为 ${spec.displayName}", Toast.LENGTH_SHORT).show()
                                                } else {
                                                    app.settingsStore.update { it.copy(dualRefinedModelId = spec.id) }
                                                    Toast.makeText(this@MainActivity, "精译轨已设为 ${spec.displayName}", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            onToggleRunMode = { rm ->
                                                app.settingsStore.update { it.copy(translationRunMode = rm) }
                                            },
                                            onUninstall = { spec ->
                                                app.modelRegistry.uninstall(spec)
                                                Toast.makeText(this@MainActivity, "已卸载 ${spec.displayName}", Toast.LENGTH_SHORT).show()
                                            },
                                            onImportLocalGguf = { uri ->
                                                val name = queryFileName(uri) ?: "imported_model.gguf"
                                                val adapter = when {
                                                    name.contains("galtransl", ignoreCase = true) -> "galtransl_v3"
                                                    name.contains("manga-zh", ignoreCase = true) || name.contains("fumeto", ignoreCase = true) -> "fumeto_ja_zh_v1"
                                                    name.contains("qwen", ignoreCase = true) -> "qwen3_v1"
                                                    name.contains("sakura", ignoreCase = true) -> "sakura_v1"
                                                    name.contains("gemma", ignoreCase = true) -> "gemma_translate_v1"
                                                    name.contains("exaone", ignoreCase = true) -> "exaone_v1"
                                                    else -> "hymt3_v1"
                                                }
                                                Toast.makeText(this@MainActivity, "正在后台导入 $name…", Toast.LENGTH_LONG).show()
                                                uiScope.launch {
                                                    val res = withContext(Dispatchers.IO) {
                                                        app.modelRegistry.importLocalGguf(uri, name, adapter)
                                                    }
                                                    res.onSuccess { spec ->
                                                        app.settingsStore.update { it.copy(activeLlmModelId = spec.id) }
                                                        Toast.makeText(this@MainActivity, "已导入并启用 ${spec.displayName}", Toast.LENGTH_SHORT).show()
                                                    }.onFailure { e ->
                                                        Toast.makeText(this@MainActivity, "导入失败：${e.message}", Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            }
                                        )
                                        2 -> DebugTestScreen(
                                            settings = settings,
                                            scrollState = debugScroll,
                                            pipeline = app.pipeline,
                                            onSwitchMode = { app.settingsStore.switchComicMode(it) }
                                        )
                                        else -> SettingsScreen(
                                            settings = settings,
                                            scrollState = settingsScroll,
                                            contextPairs = contextPairs,
                                            isNmtOnly = isNmtOnly,
                                            activeModelName = if (settings.translationRunMode == TranslationRunMode.DUAL_PARALLEL) {
                                                dualRefinedModel?.displayName ?: activeModel?.displayName.orEmpty()
                                            } else {
                                                activeModel?.displayName.orEmpty()
                                            },
                                            activeModelSizeBytes = if (settings.translationRunMode == TranslationRunMode.DUAL_PARALLEL) {
                                                dualRefinedModel?.sizeBytes ?: activeModel?.sizeBytes ?: 0L
                                            } else {
                                                activeModel?.sizeBytes ?: 0L
                                            },
                                            onUpdate = { app.settingsStore.update(it) },
                                            onSwitchSeries = { id ->
                                                app.settingsStore.switchSeriesProfile(id)
                                                Toast.makeText(this@MainActivity, "已切换作品预设", Toast.LENGTH_SHORT).show()
                                            },
                                            onCreateSeries = { name ->
                                                val created = app.settingsStore.createSeriesProfile(name)
                                                if (created != null) {
                                                    Toast.makeText(this@MainActivity, "已新建「${created.name}」", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            onDeleteActiveSeries = {
                                                app.pipeline.clearContextMemory(settings.activeSeriesId)
                                                contextRev++
                                                app.settingsStore.deleteActiveSeriesProfile()
                                                Toast.makeText(this@MainActivity, "已删除当前作品预设", Toast.LENGTH_SHORT).show()
                                            },
                                            onAddGlossary = { s, t -> app.settingsStore.addGlossary(s, t) },
                                            onRemoveGlossary = { s -> app.settingsStore.removeGlossary(s) },
                                            onRemoveContextPair = { idx ->
                                                app.pipeline.removeContextPair(settings.activeSeriesId, idx)
                                                contextRev++
                                                Toast.makeText(this@MainActivity, "已移除该条连读记忆", Toast.LENGTH_SHORT).show()
                                            },
                                            onClearContext = {
                                                app.pipeline.clearContextMemory(settings.activeSeriesId)
                                                contextRev++
                                                Toast.makeText(this@MainActivity, "已清空当前作品的连读记忆", Toast.LENGTH_SHORT).show()
                                            },
                                            onReplayOnboarding = { app.settingsStore.setOnboardingCompleted(false) }
                                        )
                                    }
                                }
                                    }

                                    // Collapsing frosted glass compact header appearing smoothly on scroll
                                    MochiCompactFloatingTopBar(
                                        title = NavItems[selectedTab].label,
                                        visible = showCompactTopBar,
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .statusBarsPadding()
                                    )

                                    // Floating Liquid Glass Capsule Tab Bar
                                    FloatingCapsuleNavBar(
                                        items = NavItems,
                                        selectedIndex = selectedTab,
                                        collapsed = navCollapsed,
                                        onSelect = { selectedTab = it },
                                        onReselect = { tab ->
                                            navCollapsed = false
                                            uiScope.launch {
                                                when (tab) {
                                                    0 -> homeScroll.animateScrollTo(0)
                                                    1 -> modelsListState.animateScrollToItem(0)
                                                    2 -> debugScroll.animateScrollTo(0)
                                                    else -> settingsScroll.animateScrollTo(0)
                                                }
                                            }
                                        },
                                        modifier = Modifier.align(Alignment.BottomCenter)
                                    )
                                }
                            }
                        }
                    }

                    // Opening brand splash overlay (~1.15s)
                    if (showSplash) {
                        SplashIntroOverlay(onFinished = { showSplash = false })
                    }
                }
            }
        }
    }

    private fun queryFileName(uri: Uri): String? {
        return contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }
}
