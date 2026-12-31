package com.nothingsync.app

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.nothingsync.app.service.ListenerGuardianJobService
import com.nothingsync.app.ui.MainViewModel
import com.nothingsync.app.ui.components.LivePulsingDot
import com.nothingsync.app.ui.screens.AppsScreen
import com.nothingsync.app.ui.screens.OppoSetupScreen
import com.nothingsync.app.ui.screens.RingtonesScreen
import com.nothingsync.app.ui.screens.WallpapersScreen
import com.nothingsync.app.ui.theme.NothingColors
import com.nothingsync.app.ui.theme.NothingSyncTheme
import com.nothingsync.app.util.OppoSetupHelper

private enum class NothingTab(val label: String, val icon: ImageVector) {
    RINGTONES("TONES", Icons.Rounded.GraphicEq),
    APPS("APPS", Icons.Rounded.Apps),
    WALLPAPERS("WALLS", Icons.Rounded.Wallpaper),
    OPPO_SETUP("SETUP", Icons.Rounded.Shield)
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        ListenerGuardianJobService.schedule(this)
        applyExcludeFromRecents(NothingSyncApp.from(this).preferencesStore.isExcludeFromRecentsEnabled())

        setContent {
            NothingSyncTheme {
                NothingSyncRoot(
                    viewModel = viewModel,
                    onApplyExcludeFromRecents = ::applyExcludeFromRecents
                )
            }
        }
    }

    private fun applyExcludeFromRecents(exclude: Boolean) {
        try {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
            am.appTasks.forEach { task ->
                task.setExcludeFromRecents(exclude)
            }
        } catch (_: Exception) {}
    }

    override fun onStop() {
        super.onStop()
        // Never leave live preview audio/torch running if user leaves the UI
        viewModel.stopPreview()
    }
}

@Composable
private fun NothingSyncRoot(
    viewModel: MainViewModel,
    onApplyExcludeFromRecents: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var currentTab by rememberSaveable { mutableStateOf(NothingTab.RINGTONES) }
    val snackbarHostState = remember { SnackbarHostState() }

    val tones by viewModel.tones.collectAsState()
    val selectedCategory by viewModel.selectedCategory.collectAsState()
    val selectedCallToneId by viewModel.selectedCallToneId.collectAsState()
    val selectedNotifToneId by viewModel.selectedNotifToneId.collectAsState()
    val playingToneId by viewModel.playingToneId.collectAsState()
    val analyzingToneId by viewModel.analyzingToneId.collectAsState()
    val playbackProgress by viewModel.playbackProgress.collectAsState()
    val isTorchLit by viewModel.isTorchLit.collectAsState()
    val sensitivity by viewModel.sensitivity.collectAsState()
    val syncOffsetMs by viewModel.syncOffsetMs.collectAsState()
    val lastTriggerDiagnostic by viewModel.lastTriggerDiagnostic.collectAsState()
    val excludeFromRecents by viewModel.excludeFromRecents.collectAsState()
    val timelines by viewModel.timelines.collectAsState()
    val guards by viewModel.guards.collectAsState()
    val installedApps by viewModel.installedApps.collectAsState()
    val enabledPackages by viewModel.enabledNotifPackages.collectAsState()
    val isLoadingApps by viewModel.isLoadingApps.collectAsState()
    val oppoStatus by viewModel.oppoStatus.collectAsState()
    val isNotifListenerBound by viewModel.isNotifListenerBound.collectAsState()
    val updateState by viewModel.updateState.collectAsState()
    val wallpapers by viewModel.wallpapers.collectAsState()
    val isLoadingWallpapers by viewModel.isLoadingWallpapers.collectAsState()
    val wallpaperError by viewModel.wallpaperError.collectAsState()
    val downloadedWallpaperIds by viewModel.downloadedWallpaperIds.collectAsState()
    val downloadingWallpaperId by viewModel.downloadingWallpaperId.collectAsState()
    val wallpaperDownloadProgress by viewModel.wallpaperDownloadProgress.collectAsState()

    val hasPendingUpdate = updateState is com.nothingsync.app.util.UpdateUiState.UpdateAvailable ||
        updateState is com.nothingsync.app.util.UpdateUiState.ReadyToInstall

    // Sync excludeFromRecents immediately whenever toggled
    LaunchedEffect(excludeFromRecents) {
        onApplyExcludeFromRecents(excludeFromRecents)
    }

    // Lazy-load GitHub wallpaper catalog only when user opens the Wallpapers tab
    LaunchedEffect(currentTab) {
        if (currentTab == NothingTab.WALLPAPERS && wallpapers.isEmpty() && !isLoadingWallpapers) {
            viewModel.loadWallpaperCatalog()
        }
    }

    // Refresh Oppo Setup checklist every time user returns from ColorOS Settings
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshOppoSetupStatus()
        onApplyExcludeFromRecents(excludeFromRecents)
    }

    // Collect transient status messages
    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Storage Access Framework (ACTION_OPEN_DOCUMENT) launcher for importing .mp3 / .ogg files
    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
                // Safe to ignore because ToneRepository copies the file into app internal storage
            }
            viewModel.importAudioUri(uri)
        }
    }

    // Runtime READ_PHONE_STATE permission launcher
    val phonePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshOppoSetupStatus()
        if (!granted && !OppoSetupHelper.hasReadPhoneState(context)) {
            OppoSetupHelper.openAppDetailsSettings(context)
        }
    }

    // Runtime POST_NOTIFICATIONS permission launcher (Android 13+ / API 33+)
    val postNotifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshOppoSetupStatus()
        if (!granted && !OppoSetupHelper.hasPostNotificationsPermission(context)) {
            OppoSetupHelper.openAppNotificationSettings(context)
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(NothingColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
        containerColor = NothingColors.Background,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = NothingColors.CardElevated,
                    contentColor = NothingColors.TextPrimary,
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        topBar = {
            NothingTopBar(
                isTorchLit = isTorchLit,
                isPreviewPlaying = playingToneId != null,
                oemBadgeLabel = oppoStatus.deviceProfile.badgeShort,
                setupReadyCount = oppoStatus.completedCount,
                setupTotalCount = oppoStatus.totalRequiredCount,
                hasPendingUpdate = hasPendingUpdate,
                onSetupBadgeClick = { currentTab = NothingTab.OPPO_SETUP }
            )
        },
        bottomBar = {
            NothingBottomNavBar(
                currentTab = currentTab,
                setupIncomplete = oppoStatus.completedCount < oppoStatus.totalRequiredCount || hasPendingUpdate,
                onSelectTab = { currentTab = it }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (currentTab) {
                NothingTab.RINGTONES -> RingtonesScreen(
                    tones = tones,
                    selectedCategory = selectedCategory,
                    selectedCallToneId = selectedCallToneId,
                    selectedNotifToneId = selectedNotifToneId,
                    playingToneId = playingToneId,
                    analyzingToneId = analyzingToneId,
                    playbackProgress = playbackProgress,
                    isTorchLit = isTorchLit,
                    sensitivity = sensitivity,
                    syncOffsetMs = syncOffsetMs,
                    timelines = timelines,
                    onSelectCategory = viewModel::selectCategory,
                    onTogglePlay = viewModel::togglePlayPreview,
                    onSensitivityChange = viewModel::updateSensitivity,
                    onSyncOffsetChange = viewModel::updateSyncOffsetMs,
                    onSetCallSync = viewModel::setAsCallSyncTone,
                    onSetNotifSync = viewModel::setAsNotifSyncTone,
                    onSetSystemTone = { tone, asRingtone ->
                        viewModel.setAsSystemRingtone(
                            tone = tone,
                            asRingtone = asRingtone,
                            onNeedsWritePermission = { OppoSetupHelper.openWriteSettings(context) }
                        )
                    },
                    onImportAudioClick = {
                        openDocumentLauncher.launch(arrayOf("audio/ogg", "audio/mpeg", "audio/*"))
                    },
                    onDeleteImported = viewModel::deleteImportedTone
                )

                NothingTab.APPS -> AppsScreen(
                    guards = guards,
                    tones = tones,
                    selectedNotifToneId = selectedNotifToneId,
                    playingToneId = playingToneId,
                    installedApps = installedApps,
                    enabledPackages = enabledPackages,
                    isLoadingApps = isLoadingApps,
                    isNotifListenerEnabled = oppoStatus.isNotificationAccessEnabled,
                    canDrawOverlays = oppoStatus.canDrawOverlays,
                    onUpdateGuards = viewModel::updateSmartGuards,
                    onSelectNotifTone = viewModel::setAsNotifSyncTone,
                    onTogglePlayTone = viewModel::togglePlayPreview,
                    onPreviewScreenEffect = {
                        viewModel.previewScreenEffectNoFlash(
                            onNeedsOverlayPermission = { OppoSetupHelper.openOverlayPermissionSettings(context) }
                        )
                    },
                    onTestNotifService = viewModel::triggerTestNotificationService,
                    onToggleApp = viewModel::toggleNotifPackage,
                    onOpenNotifAccess = { OppoSetupHelper.openNotificationListenerSettings(context) },
                    onOpenOverlayPermission = { OppoSetupHelper.openOverlayPermissionSettings(context) }
                )

                NothingTab.WALLPAPERS -> WallpapersScreen(
                    wallpapers = wallpapers,
                    isLoadingCatalog = isLoadingWallpapers,
                    catalogError = wallpaperError,
                    downloadedIds = downloadedWallpaperIds,
                    downloadingId = downloadingWallpaperId,
                    downloadProgress = wallpaperDownloadProgress,
                    wallpaperRepository = viewModel.wallpaperRepository,
                    onRefreshCatalog = viewModel::loadWallpaperCatalog,
                    onDownloadOnly = viewModel::downloadWallpaperOnly,
                    onApplyWallpaper = viewModel::applyWallpaper,
                    onSaveToGallery = viewModel::saveWallpaperToGallery
                )

                NothingTab.OPPO_SETUP -> OppoSetupScreen(
                    status = oppoStatus,
                    isNotifListenerBound = isNotifListenerBound,
                    excludeFromRecents = excludeFromRecents,
                    lastTriggerDiagnostic = lastTriggerDiagnostic,
                    updateState = updateState,
                    onRequestPhoneState = {
                        if (OppoSetupHelper.hasReadPhoneState(context)) {
                            OppoSetupHelper.openAppDetailsSettings(context)
                        } else {
                            phonePermissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
                        }
                    },
                    onRequestPostNotifications = {
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            if (OppoSetupHelper.hasPostNotificationsPermission(context)) {
                                OppoSetupHelper.openAppNotificationSettings(context)
                            } else {
                                postNotifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        } else {
                            OppoSetupHelper.openAppNotificationSettings(context)
                        }
                    },
                    onOpenWriteSettings = { OppoSetupHelper.openWriteSettings(context) },
                    onOpenBatteryOptimization = { OppoSetupHelper.openBatteryOptimizationSettings(context) },
                    onOpenNotificationAccess = { OppoSetupHelper.openNotificationListenerSettings(context) },
                    onOpenOppoAutoLaunch = { viewModel.openOppoAutoLaunch() },
                    onOpenOverlayPermission = { OppoSetupHelper.openOverlayPermissionSettings(context) },
                    onToggleExcludeFromRecents = viewModel::setExcludeFromRecents,
                    onToggleAutoLaunchConfirmed = viewModel::setOppoAutoLaunchConfirmed,
                    onRunHardwareTorchTest = viewModel::runHardwareTorchTest,
                    onCheckUpdate = { viewModel.checkForUpdates(silent = false) },
                    onDownloadUpdate = viewModel::downloadAndInstallUpdate,
                    onInstallUpdate = viewModel::installDownloadedUpdate
                )
            }
        }
    }
}

@Composable
private fun NothingTopBar(
    isTorchLit: Boolean,
    isPreviewPlaying: Boolean,
    oemBadgeLabel: String,
    setupReadyCount: Int,
    setupTotalCount: Int,
    hasPendingUpdate: Boolean,
    onSetupBadgeClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(NothingColors.Background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "NOTHING",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    letterSpacing = 3.sp,
                    color = NothingColors.TextPrimary
                )
                Text(
                    text = "SYNC",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    letterSpacing = 3.sp,
                    color = NothingColors.NothingRed
                )
                Spacer(modifier = Modifier.width(8.dp))
                LivePulsingDot(
                    isActive = isTorchLit || isPreviewPlaying,
                    isTorchLit = isTorchLit,
                    dotSize = 7.dp
                )
            }

            val allReady = setupReadyCount == setupTotalCount
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (hasPendingUpdate) NothingColors.NothingRedDim else NothingColors.CardSurface)
                    .border(
                        1.dp,
                        when {
                            hasPendingUpdate -> NothingColors.NothingRed
                            allReady -> NothingColors.StatusGreen
                            else -> NothingColors.Border
                        },
                        RoundedCornerShape(14.dp)
                    )
                    .clickable(onClick = onSetupBadgeClick)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                hasPendingUpdate -> NothingColors.NothingRed
                                allReady -> NothingColors.StatusGreen
                                else -> NothingColors.NothingRed
                            }
                        )
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (hasPendingUpdate) "UPDATE" else "$oemBadgeLabel $setupReadyCount/$setupTotalCount",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 1.sp,
                    color = NothingColors.TextPrimary
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = NothingColors.Border)
    }
}

@Composable
private fun NothingBottomNavBar(
    currentTab: NothingTab,
    setupIncomplete: Boolean,
    onSelectTab: (NothingTab) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(NothingColors.Background)
    ) {
        HorizontalDivider(thickness = 1.dp, color = NothingColors.Border)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            NothingTab.entries.forEach { tab ->
                val selected = tab == currentTab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) NothingColors.CardSurface else NothingColors.Background)
                        .border(
                            1.dp,
                            if (selected) NothingColors.BorderStrong else NothingColors.Background,
                            RoundedCornerShape(12.dp)
                        )
                        .clickable { onSelectTab(tab) }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = if (selected) NothingColors.NothingRed else NothingColors.TextMuted,
                                modifier = Modifier.size(20.dp)
                            )
                            if (tab == NothingTab.OPPO_SETUP && setupIncomplete) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .align(Alignment.TopEnd)
                                        .clip(CircleShape)
                                        .background(NothingColors.NothingRed)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = tab.label,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 9.sp,
                            letterSpacing = 1.sp,
                            color = if (selected) NothingColors.TextPrimary else NothingColors.TextMuted
                        )
                    }
                }
            }
        }
    }
}
