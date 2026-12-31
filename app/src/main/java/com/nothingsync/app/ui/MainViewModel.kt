package com.nothingsync.app.ui

import android.app.Application
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nothingsync.app.BuildConfig
import com.nothingsync.app.NothingSyncApp
import com.nothingsync.app.data.FlashTimeline
import com.nothingsync.app.data.InstalledAppItem
import com.nothingsync.app.data.InstalledAppsRepository
import com.nothingsync.app.data.Sensitivity
import com.nothingsync.app.data.SmartGuardsConfig
import com.nothingsync.app.data.ToneCategory
import com.nothingsync.app.data.ToneItem
import com.nothingsync.app.service.GlyphNotificationListener
import com.nothingsync.app.service.TorchSyncService
import com.nothingsync.app.util.InstallLaunchResult
import com.nothingsync.app.util.OppoSetupHelper
import com.nothingsync.app.util.OppoSetupStatus
import com.nothingsync.app.util.ReleaseInfo
import com.nothingsync.app.util.SystemRingtoneHelper
import com.nothingsync.app.util.SystemToneResult
import com.nothingsync.app.util.UpdateManager
import com.nothingsync.app.util.UpdateUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as NothingSyncApp
    private val prefs = app.preferencesStore
    private val toneRepo = app.toneRepository
    private val syncEngine = app.flashSyncEngine
    private val livePlayer = app.liveSyncPlayer
    private val torchController = app.torchController
    private val appsRepo = InstalledAppsRepository(application)
    val wallpaperRepository = com.nothingsync.app.data.WallpaperRepository(application)

    val selectedCallToneId: StateFlow<String> = prefs.selectedCallToneId
    val selectedNotifToneId: StateFlow<String> = prefs.selectedNotifToneId
    val sensitivity: StateFlow<Sensitivity> = prefs.sensitivity
    val syncOffsetMs: StateFlow<Int> = prefs.syncOffsetMs
    val lastTriggerDiagnostic: StateFlow<String> = prefs.lastTriggerDiagnostic
    val excludeFromRecents: StateFlow<Boolean> = prefs.excludeFromRecents
    val guards: StateFlow<SmartGuardsConfig> = prefs.guards
    val enabledNotifPackages: StateFlow<Set<String>> = prefs.enabledNotifPackages
    val oppoAutoLaunchConfirmed: StateFlow<Boolean> = prefs.oppoAutoLaunchConfirmed

    val playingToneId: StateFlow<String?> = livePlayer.playingToneId
    val playbackProgress: StateFlow<Float> = livePlayer.playbackProgress
    val isTorchLit: StateFlow<Boolean> = torchController.isTorchLit
    val isNotifListenerBound: StateFlow<Boolean> = GlyphNotificationListener.isServiceBound

    private val _tones = MutableStateFlow<List<ToneItem>>(emptyList())
    val tones: StateFlow<List<ToneItem>> = _tones.asStateFlow()

    private val _selectedCategory = MutableStateFlow(ToneCategory.CALLS)
    val selectedCategory: StateFlow<ToneCategory> = _selectedCategory.asStateFlow()

    private val _timelines = MutableStateFlow<Map<String, FlashTimeline>>(emptyMap())
    val timelines: StateFlow<Map<String, FlashTimeline>> = _timelines.asStateFlow()

    private val _analyzingToneId = MutableStateFlow<String?>(null)
    val analyzingToneId: StateFlow<String?> = _analyzingToneId.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppItem>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppItem>> = _installedApps.asStateFlow()

    private val _isLoadingApps = MutableStateFlow(false)
    val isLoadingApps: StateFlow<Boolean> = _isLoadingApps.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val _wallpapers = MutableStateFlow<List<com.nothingsync.app.data.NothingWallpaper>>(emptyList())
    val wallpapers: StateFlow<List<com.nothingsync.app.data.NothingWallpaper>> = _wallpapers.asStateFlow()

    private val _isLoadingWallpapers = MutableStateFlow(false)
    val isLoadingWallpapers: StateFlow<Boolean> = _isLoadingWallpapers.asStateFlow()

    private val _wallpaperError = MutableStateFlow<String?>(null)
    val wallpaperError: StateFlow<String?> = _wallpaperError.asStateFlow()

    private val _downloadedWallpaperIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadedWallpaperIds: StateFlow<Set<String>> = _downloadedWallpaperIds.asStateFlow()

    private val _downloadingWallpaperId = MutableStateFlow<String?>(null)
    val downloadingWallpaperId: StateFlow<String?> = _downloadingWallpaperId.asStateFlow()

    private val _wallpaperDownloadProgress = MutableStateFlow(0f)
    val wallpaperDownloadProgress: StateFlow<Float> = _wallpaperDownloadProgress.asStateFlow()

    private val _oppoStatus = MutableStateFlow(
        OppoSetupHelper.checkStatus(
            context = application,
            autoLaunchConfirmed = prefs.isOppoAutoLaunchConfirmed(),
            rearFlashCameraId = torchController.getFlashCameraId()
        )
    )
    val oppoStatus: StateFlow<OppoSetupStatus> = _oppoStatus.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    init {
        loadTonesAndWarmActiveTimelines()
        loadInstalledApps()
        checkForUpdates(silent = true)
    }

    private fun loadTonesAndWarmActiveTimelines() {
        viewModelScope.launch {
            val loaded = toneRepo.loadAllTones()
            _tones.value = loaded

            // Ensure default selected Call & Notif tone IDs exist
            val callTone = loaded.firstOrNull { it.id == prefs.getSelectedCallToneId() }
                ?: loaded.firstOrNull { it.category == ToneCategory.CALLS }
                ?: loaded.firstOrNull()
            if (callTone != null && callTone.id != prefs.getSelectedCallToneId()) {
                prefs.setSelectedCallToneId(callTone.id)
            }

            val notifTone = loaded.firstOrNull { it.id == prefs.getSelectedNotifToneId() }
                ?: loaded.firstOrNull { it.category == ToneCategory.NOTIFICATIONS }
                ?: loaded.firstOrNull()
            if (notifTone != null && notifTone.id != prefs.getSelectedNotifToneId()) {
                prefs.setSelectedNotifToneId(notifTone.id)
            }

            // Pre-cache active Call & Notif timelines immediately so incoming calls flash in < 2ms
            val sens = prefs.getSensitivity()
            callTone?.let { ensureTimelineCached(it, sens) }
            notifTone?.let { ensureTimelineCached(it, sens) }

            // Lazily resolve durations in background for crisp display
            launch(Dispatchers.IO) {
                val updated = loaded.map { item ->
                    val dur = toneRepo.resolveDurationMs(item)
                    if (dur > 0L) item.copy(durationMs = dur) else item
                }
                _tones.value = updated
            }
        }
    }

    fun loadInstalledApps() {
        if (_isLoadingApps.value) return
        viewModelScope.launch {
            _isLoadingApps.value = true
            try {
                _installedApps.value = appsRepo.loadLaunchableApps()
            } finally {
                _isLoadingApps.value = false
            }
        }
    }

    fun selectCategory(category: ToneCategory) {
        _selectedCategory.value = category
    }

    fun updateSyncOffsetMs(offsetMs: Int) {
        prefs.setSyncOffsetMs(offsetMs)
    }

    fun setExcludeFromRecents(enabled: Boolean) {
        prefs.setExcludeFromRecentsEnabled(enabled)
        emitMessage(
            if (enabled) "Anti-Swipe ON — NothingSync is hidden from Recent Apps so you can't swipe it away."
            else "NothingSync will appear in Recent Apps normally."
        )
    }

    fun togglePlayPreview(tone: ToneItem) {
        if (playingToneId.value == tone.id) {
            livePlayer.stop()
            return
        }
        viewModelScope.launch {
            val sens = prefs.getSensitivity()
            val timeline = ensureTimelineCached(tone, sens)
            livePlayer.play(
                tone = tone,
                timeline = timeline,
                syncOffsetProvider = { 0 }, // Preview starts directly with local MediaPlayer
                useTorch = true,
                screenEffect = null,
                onError = { err -> emitMessage(err) }
            )
        }
    }

    /**
     * Live preview of the selected minimal notification screen effect synced to the tone's beats
     * WITHOUT turning on the rear camera flashlight.
     */
    fun previewScreenEffectNoFlash(
        onNeedsOverlayPermission: () -> Unit
    ) {
        if (!app.screenOverlayController.canDrawOverlay()) {
            emitMessage("Allow 'Display over other apps' so clean screen effects can show over notifications.")
            onNeedsOverlayPermission()
            return
        }
        val guards = prefs.getSmartGuards()
        val tone = _tones.value.firstOrNull { it.id == prefs.getSelectedNotifToneId() }
            ?: _tones.value.firstOrNull { it.category == ToneCategory.NOTIFICATIONS }
            ?: _tones.value.firstOrNull()
            ?: return

        viewModelScope.launch {
            val timeline = ensureTimelineCached(tone, prefs.getSensitivity())
            livePlayer.play(
                tone = tone,
                timeline = timeline,
                syncOffsetProvider = { 0 },
                useTorch = false,
                screenEffect = guards.screenEffectStyle to guards.screenEffectColor,
                onError = { err -> emitMessage(err) }
            )
        }
    }

    fun stopPreview() {
        livePlayer.stop()
    }

    /**
     * Updates sensitivity and regenerates active timelines on demand.
     * If a tone is currently playing live preview, restarts it seamlessly with the new rhythm.
     */
    fun updateSensitivity(newSensitivity: Sensitivity) {
        if (prefs.getSensitivity() == newSensitivity) return
        prefs.setSensitivity(newSensitivity)

        val currentlyPlayingId = playingToneId.value
        viewModelScope.launch {
            val all = _tones.value
            val targets = buildSet {
                all.firstOrNull { it.id == prefs.getSelectedCallToneId() }?.let(::add)
                all.firstOrNull { it.id == prefs.getSelectedNotifToneId() }?.let(::add)
                if (currentlyPlayingId != null) {
                    all.firstOrNull { it.id == currentlyPlayingId }?.let(::add)
                }
            }

            // Clear stale in-memory timeline display for old sensitivity
            _timelines.value = emptyMap()

            var playingTimeline: FlashTimeline? = null
            var playingTone: ToneItem? = null
            for (tone in targets) {
                val regenerated = ensureTimelineCached(tone, newSensitivity, forceRegenerate = true)
                if (tone.id == currentlyPlayingId) {
                    playingTimeline = regenerated
                    playingTone = tone
                }
            }

            if (playingTone != null && playingTimeline != null) {
                livePlayer.play(
                    tone = playingTone,
                    timeline = playingTimeline,
                    syncOffsetProvider = { 0 },
                    onError = { err -> emitMessage(err) }
                )
            }
            emitMessage("Sensitivity set to ${newSensitivity.label} — timelines regenerated.")
        }
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (_updateState.value is UpdateUiState.Checking || _updateState.value is UpdateUiState.Downloading) return
        viewModelScope.launch {
            if (!silent) {
                _updateState.value = UpdateUiState.Checking
            }
            val result = UpdateManager.checkForUpdate()
            result.onSuccess { release ->
                if (release != null) {
                    _updateState.value = UpdateUiState.UpdateAvailable(release)
                    if (!silent) {
                        emitMessage("Update ${release.tagName} available on GitHub!")
                    }
                } else {
                    if (!silent) {
                        _updateState.value = UpdateUiState.UpToDate(BuildConfig.VERSION_NAME)
                        emitMessage("NothingSync v${BuildConfig.VERSION_NAME} is up to date.")
                    }
                }
            }.onFailure { err ->
                if (!silent) {
                    val msg = err.message ?: "Unable to reach GitHub Releases."
                    _updateState.value = UpdateUiState.Error(msg)
                    emitMessage(msg)
                }
            }
        }
    }

    fun downloadAndInstallUpdate(release: ReleaseInfo) {
        if (_updateState.value is UpdateUiState.Downloading) return
        viewModelScope.launch {
            _updateState.value = UpdateUiState.Downloading(
                release = release,
                progress = 0f,
                downloadedMb = 0f,
                totalMb = release.apkSizeBytes / (1024f * 1024f)
            )
            val downloadResult = UpdateManager.downloadUpdateApk(app, release) { pct, dlMb, totalMb ->
                _updateState.value = UpdateUiState.Downloading(release, pct, dlMb, totalMb)
            }
            downloadResult.onSuccess { apkFile ->
                _updateState.value = UpdateUiState.ReadyToInstall(release, apkFile)
                launchInstallerForFile(apkFile)
            }.onFailure { err ->
                val msg = err.message ?: "Download failed."
                _updateState.value = UpdateUiState.Error(msg)
                emitMessage(msg)
            }
        }
    }

    fun installDownloadedUpdate() {
        val current = _updateState.value
        if (current is UpdateUiState.ReadyToInstall) {
            launchInstallerForFile(current.apkFile)
        }
    }

    private fun launchInstallerForFile(apkFile: java.io.File) {
        when (val res = UpdateManager.launchApkInstaller(app, apkFile)) {
            InstallLaunchResult.Launched -> {
                emitMessage("Launching Android installer — your settings will be kept.")
            }
            InstallLaunchResult.NeedsInstallPermission -> {
                emitMessage("Allow 'Install unknown apps' for NothingSync, then tap Install Update.")
            }
            is InstallLaunchResult.Error -> {
                emitMessage(res.message)
            }
        }
    }

    fun setAsCallSyncTone(tone: ToneItem) {
        prefs.setSelectedCallToneId(tone.id)
        viewModelScope.launch {
            val tl = ensureTimelineCached(tone, prefs.getSensitivity())
            emitMessage("Call sync set to ${tone.displayName} (${tl.mode.badge}, ${tl.activePulseCount} pulses)")
        }
    }

    fun setAsNotifSyncTone(tone: ToneItem) {
        prefs.setSelectedNotifToneId(tone.id)
        viewModelScope.launch {
            val tl = ensureTimelineCached(tone, prefs.getSensitivity())
            emitMessage("Notification sync set to ${tone.displayName} (${tl.mode.badge}, ${tl.activePulseCount} pulses)")
        }
    }

    fun setAsSystemRingtone(
        tone: ToneItem,
        asRingtone: Boolean,
        onNeedsWritePermission: () -> Unit
    ) {
        viewModelScope.launch {
            when (val res = SystemRingtoneHelper.setAsSystemTone(app, toneRepo, tone, asRingtone)) {
                is SystemToneResult.Success -> {
                    val label = if (res.isRingtone) "system Ringtone" else "system Notification sound"
                    emitMessage("Set ${res.toneName} as $label.")
                }
                SystemToneResult.NeedsWriteSettingsPermission -> {
                    emitMessage("Grant 'Modify system settings' to set system tones.")
                    onNeedsWritePermission()
                }
                is SystemToneResult.Error -> {
                    emitMessage(res.message)
                }
            }
        }
    }

    fun importAudioUri(uri: Uri) {
        viewModelScope.launch {
            val result = toneRepo.importFromUri(uri)
            result.onSuccess { imported ->
                val updated = toneRepo.loadAllTones()
                _tones.value = updated
                _selectedCategory.value = ToneCategory.IMPORTED
                val tl = ensureTimelineCached(imported, prefs.getSensitivity())
                emitMessage("Imported ${imported.displayName} (${tl.mode.badge} • ${tl.activePulseCount} pulses)")
            }.onFailure { err ->
                emitMessage(err.message ?: "Failed to import audio file.")
            }
        }
    }

    fun deleteImportedTone(tone: ToneItem) {
        viewModelScope.launch {
            if (playingToneId.value == tone.id) livePlayer.stop()
            val deleted = toneRepo.deleteImportedTone(tone)
            if (deleted) {
                syncEngine.clearCacheForTone(tone.id)
                val updated = toneRepo.loadAllTones()
                _tones.value = updated
                if (prefs.getSelectedCallToneId() == tone.id) {
                    updated.firstOrNull { it.category == ToneCategory.CALLS }
                        ?.let { prefs.setSelectedCallToneId(it.id) }
                }
                if (prefs.getSelectedNotifToneId() == tone.id) {
                    updated.firstOrNull { it.category == ToneCategory.NOTIFICATIONS }
                        ?.let { prefs.setSelectedNotifToneId(it.id) }
                }
                emitMessage("Removed ${tone.displayName}.")
            }
        }
    }

    fun toggleNotifPackage(packageName: String, enabled: Boolean) {
        prefs.setPackageEnabled(packageName, enabled)
    }

    fun updateSmartGuards(transform: (SmartGuardsConfig) -> SmartGuardsConfig) {
        prefs.updateSmartGuards(transform)
    }

    fun setOppoAutoLaunchConfirmed(confirmed: Boolean) {
        prefs.setOppoAutoLaunchConfirmed(confirmed)
        refreshOppoSetupStatus()
    }

    fun refreshOppoSetupStatus() {
        _oppoStatus.value = OppoSetupHelper.checkStatus(
            context = app,
            autoLaunchConfirmed = prefs.isOppoAutoLaunchConfirmed(),
            rearFlashCameraId = torchController.getFlashCameraId()
        )
    }

    fun triggerTestNotificationService() {
        livePlayer.stop()
        try {
            ContextCompat.startForegroundService(
                app,
                TorchSyncService.createNotifSyncIntent(
                    context = app,
                    sourceLabel = "Test Alert",
                    bypassGuards = true
                )
            )
            emitMessage("Triggered TorchSyncService one-shot notification flash.")
        } catch (e: Exception) {
            emitMessage("Could not start test flash: ${e.message}")
        }
    }

    fun runHardwareTorchTest() {
        if (!torchController.hasFlashHardware()) {
            emitMessage("No rear camera flash hardware detected on this device.")
            return
        }
        livePlayer.runQuickHardwarePulseTest()
        emitMessage("Pulsing rear camera LED (45ms-safe test pattern).")
    }

    fun openOppoAutoLaunch() {
        val msg = OppoSetupHelper.openOppoAutoLaunchSettings(app)
        emitMessage(msg)
    }

    fun loadWallpaperCatalog() {
        if (_isLoadingWallpapers.value) return
        viewModelScope.launch {
            _isLoadingWallpapers.value = true
            _wallpaperError.value = null
            val res = wallpaperRepository.fetchCatalog()
            res.onSuccess { list ->
                _wallpapers.value = list
                _downloadedWallpaperIds.value = list
                    .filter { wallpaperRepository.isDownloaded(it) }
                    .map { it.id }
                    .toSet()
            }.onFailure { err ->
                _wallpaperError.value = err.message ?: "Could not connect to GitHub."
            }
            _isLoadingWallpapers.value = false
        }
    }

    fun downloadWallpaperOnly(wallpaper: com.nothingsync.app.data.NothingWallpaper) {
        if (_downloadingWallpaperId.value != null) return
        viewModelScope.launch {
            _downloadingWallpaperId.value = wallpaper.id
            _wallpaperDownloadProgress.value = 0f
            val res = wallpaperRepository.downloadFullResolution(wallpaper) { pct ->
                _wallpaperDownloadProgress.value = pct
            }
            res.onSuccess {
                _downloadedWallpaperIds.value = _downloadedWallpaperIds.value + wallpaper.id
                emitMessage("Downloaded ${wallpaper.title} (${wallpaper.resolution}).")
            }.onFailure { err ->
                emitMessage(err.message ?: "Wallpaper download failed.")
            }
            _downloadingWallpaperId.value = null
            _wallpaperDownloadProgress.value = 0f
        }
    }

    fun applyWallpaper(
        wallpaper: com.nothingsync.app.data.NothingWallpaper,
        target: com.nothingsync.app.data.WallpaperTarget
    ) {
        if (_downloadingWallpaperId.value != null) return
        viewModelScope.launch {
            _downloadingWallpaperId.value = wallpaper.id
            _wallpaperDownloadProgress.value = 0f
            val dl = wallpaperRepository.downloadFullResolution(wallpaper) { pct ->
                _wallpaperDownloadProgress.value = pct
            }
            dl.onSuccess { file ->
                _downloadedWallpaperIds.value = _downloadedWallpaperIds.value + wallpaper.id
                val applied = wallpaperRepository.applyWallpaper(file, target)
                applied.onSuccess {
                    emitMessage("Applied ${wallpaper.title} to ${target.label}.")
                }.onFailure { err ->
                    emitMessage(err.message ?: "Failed to apply wallpaper.")
                }
            }.onFailure { err ->
                emitMessage(err.message ?: "Wallpaper download failed.")
            }
            _downloadingWallpaperId.value = null
            _wallpaperDownloadProgress.value = 0f
        }
    }

    fun saveWallpaperToGallery(wallpaper: com.nothingsync.app.data.NothingWallpaper) {
        if (_downloadingWallpaperId.value != null) return
        viewModelScope.launch {
            _downloadingWallpaperId.value = wallpaper.id
            _wallpaperDownloadProgress.value = 0f
            val dl = wallpaperRepository.downloadFullResolution(wallpaper) { pct ->
                _wallpaperDownloadProgress.value = pct
            }
            dl.onSuccess { file ->
                _downloadedWallpaperIds.value = _downloadedWallpaperIds.value + wallpaper.id
                val saved = wallpaperRepository.saveToGallery(wallpaper, file)
                saved.onSuccess { path ->
                    emitMessage("Saved full-res wallpaper to $path.")
                }.onFailure { err ->
                    emitMessage(err.message ?: "Could not save to Gallery.")
                }
            }.onFailure { err ->
                emitMessage(err.message ?: "Wallpaper download failed.")
            }
            _downloadingWallpaperId.value = null
            _wallpaperDownloadProgress.value = 0f
        }
    }

    private suspend fun ensureTimelineCached(
        tone: ToneItem,
        sensitivity: Sensitivity,
        forceRegenerate: Boolean = false
    ): FlashTimeline {
        _analyzingToneId.value = tone.id
        return try {
            val tl = syncEngine.getOrGenerateTimeline(tone, sensitivity, forceRegenerate)
            _timelines.value = _timelines.value + (tone.id to tl)
            tl
        } finally {
            if (_analyzingToneId.value == tone.id) {
                _analyzingToneId.value = null
            }
        }
    }

    private fun emitMessage(text: String) {
        _messages.tryEmit(text)
    }

    override fun onCleared() {
        livePlayer.stop()
        super.onCleared()
    }
}
