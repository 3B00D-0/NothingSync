package com.nothingsync.app

import android.app.Application
import com.nothingsync.app.data.PreferencesStore
import com.nothingsync.app.data.ToneRepository
import com.nothingsync.app.engine.FlashSyncEngine
import com.nothingsync.app.engine.LiveSyncPlayer
import com.nothingsync.app.engine.ScreenBeatOverlayController
import com.nothingsync.app.engine.TorchController
import com.nothingsync.app.service.TorchSyncService

class NothingSyncApp : Application() {

    lateinit var preferencesStore: PreferencesStore
        private set

    lateinit var toneRepository: ToneRepository
        private set

    lateinit var flashSyncEngine: FlashSyncEngine
        private set

    lateinit var torchController: TorchController
        private set

    lateinit var screenOverlayController: ScreenBeatOverlayController
        private set

    lateinit var liveSyncPlayer: LiveSyncPlayer
        private set

    override fun onCreate() {
        super.onCreate()
        preferencesStore = PreferencesStore(this)
        toneRepository = ToneRepository(this)
        flashSyncEngine = FlashSyncEngine(this, toneRepository)
        torchController = TorchController(this)
        screenOverlayController = ScreenBeatOverlayController(this)
        liveSyncPlayer = LiveSyncPlayer(this, torchController, screenOverlayController)
        TorchSyncService.ensureNotificationChannel(this)
        com.nothingsync.app.service.ListenerGuardianJobService.schedule(this)
    }

    companion object {
        fun from(context: android.content.Context): NothingSyncApp =
            context.applicationContext as NothingSyncApp
    }
}
